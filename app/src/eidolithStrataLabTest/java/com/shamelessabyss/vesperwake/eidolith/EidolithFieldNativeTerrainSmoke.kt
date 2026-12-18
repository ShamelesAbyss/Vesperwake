// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.FrameMetrics
import android.view.View
import android.view.ViewGroup
import android.view.Window
import com.shamelessabyss.vesperwake.BuildConfig
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank
import com.shamelessabyss.vesperwake.EidolithFieldChunkFixture
import com.shamelessabyss.vesperwake.EidolithFieldChunkWorkerEndpoint
import com.shamelessabyss.vesperwake.MainActivity
import com.shamelessabyss.vesperwake.core.EidolithChunkDelta
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.security.MessageDigest
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Actual MainActivity and visible terrain draw on the separately packaged, explicitly authorized instrumentation backend. */
internal object EidolithFieldNativeTerrainSmoke {
    fun verify(test:Instrumentation,ownerPhysicalFold:Boolean=false,windowExportApkSha256:String?=null, phase:((StrictChunkWindowWitness.Phase)->Unit)?=null):String {
        phase?.invoke(StrictChunkWindowWitness.Phase.DEVICE_BUILD)
        val ctx=test.targetContext
        check(EidolithFieldChunkFixture.nativeFixture(ctx.packageName))
        fun property(name:String)=ParcelFileDescriptor.AutoCloseInputStream(test.uiAutomation.executeShellCommand("getprop $name"))
            .bufferedReader().use { it.readText().trim() }
        val qemu=property("ro.kernel.qemu")=="1" || property("ro.boot.qemu")=="1"
        if(ownerPhysicalFold) {
            check(!qemu && Build.MODEL=="Pixel 10 Pro Fold" && Build.SUPPORTED_ABIS.contains("arm64-v8a")) {
                "Physical Field witness requires the explicitly selected Pixel 10 Pro Fold"
            }
        } else {
            check(qemu) { "CI Field witness needs a disposable emulator" }
        }
        if(windowExportApkSha256!=null) {
            check(!ownerPhysicalFold && qemu && Build.SUPPORTED_ABIS.firstOrNull()=="x86_64" &&
                BuildConfig.DEBUG && BuildConfig.EIDOLITH_FIELD_EXPORT && BuildConfig.EIDOLITH_FIELD_TERRAIN)
            check(ctx.applicationInfo.splitSourceDirs.isNullOrEmpty() &&
                windowExportApkSha256.matches(Regex("[0-9a-f]{64}")))
            phase?.invoke(StrictChunkWindowWitness.Phase.INSTALLED_HASH)
        val digest=MessageDigest.getInstance("SHA-256")
            java.io.File(ctx.applicationInfo.sourceDir).inputStream().buffered().use {
                val buf=ByteArray(64*1024)
                while(true) {
                    val n=it.read(buf)
                    if(n<=0) break
                    digest.update(buf,0,n)
                }
            }
            check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }==windowExportApkSha256) {
                "Unpinned installed offscreen export APK"
            }
        }
        phase?.invoke(StrictChunkWindowWitness.Phase.FIXTURE_SAVE)
        test.sendStatus(1,Bundle().apply {
            putString("stage",if(qemu) "eidolith-field-disposable-qemu" else "eidolith-field-owner-physical-fold")
        })
        val trace=if(qemu) StrictTimeline() else null
        try { return verifyLive(test,ctx,trace,windowExportApkSha256!=null,phase) }
        finally { trace?.close() }
    }

    private fun verifyLive(test:Instrumentation,ctx:Context,trace:StrictTimeline?,windowExport:Boolean,phase:((StrictChunkWindowWitness.Phase)->Unit)?):String {
        trace?.mark("private-fixture-save")
        val prefs=ctx.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        check(!prefs.contains("active") && checkNotNull(ctx.filesDir.list()).none { file ->
            WorldSlot.entries.any { file.startsWith(it.basename) }
        }) { "Native Field proof requires fresh disposable app data" }
        val slot=EidolithFieldChunkFixture.SLOT
        val seed=Sandbox.begin(EidolithFieldChunkFixture.SEED)
        repeat(20) { seed.tick() }
        Files.write(ctx.filesDir.toPath().resolve(slot.basename),seed.encode(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)
        check(prefs.edit().putString("active",slot.name).commit())
        trace?.mark("create-native-endpoint")
        val native=EidolithFieldNativeEndpoint(ctx,artEpoch=1)
        // Known fixture WorldLane seed gate and scope retirement protect the one test world.
        phase?.invoke(StrictChunkWindowWitness.Phase.ATLAS_REFERENCE)
        val parity=if(windowExport) LabChunkWindowReceiptAdapter(LabChunkWindowReceiptAdapter.LabAdmission(
            liveFixtureWorld=seed,hardwareSurface=Any(),
            packedAtlasSha256=LabChunkWindowReceiptAdapter.hashCanonicalBank(EidolithTerrainTileBank.prepare(ctx.assets).pixels()),
            explicitExportOnlyBuildVerified=true,disposableX86QemuVerified=true,selectedTestExplicitly=true,
            expectedChunkPixels=PrismaAtlas.CHUNK_PIXELS)) else null
        val gpuCompleted=CountDownLatch(1)
        val warmAfterWithdraw=CountDownLatch(1)
        val visibleGpuDraws=AtomicInteger()
        val fallbackWarmHits=AtomicInteger()
        var activeScope:Any?=null // UI only.
        var withdrawn=false
        var withdrawnScope:Any?=null
        var withdrawalSnapshot:EidolithFieldChunkWorkerEndpoint.Snapshot?=null
        val wrapper=object:EidolithFieldChunkWorkerEndpoint {
            override val wantsWindowChunkReceipt get()=parity!=null
            override fun begin(scope:Any) {
                parity?.begin(scope)
                activeScope=scope
                if(!withdrawn) native.begin(scope)
                else {
                    val none=EidolithChunkDelta.Known(scope,emptyMap())
                    withdrawalSnapshot=EidolithFieldChunkWorkerEndpoint.Snapshot(none,none,0)
                }
            }
            override fun snapshot(scope:Any):EidolithFieldChunkWorkerEndpoint.Snapshot =
                if(withdrawn) checkNotNull(withdrawalSnapshot) else native.snapshot(scope)
            override fun prepared(scope:Any,delta:EidolithChunkDelta.Plan) {
                if(!withdrawn) native.prepared(scope,delta)
            }
            override fun failed(scope:Any,failure:Throwable) { if(!withdrawn) native.failed(scope,failure) }
            override fun lookup(scope:Any,chunkKey:Long,canonical:IntArray):Bitmap? {
                if(withdrawn) return null
                val ready=native.lookup(scope,chunkKey,canonical)
                return if(parity==null) ready else parity.gateLookup(scope,chunkKey,canonical,ready)
            }
            override fun terrainChunkDrawn(scope:Any,key:Long,ids:IntArray,dst:Rect,clip:Rect,x:Int,y:Int,native:Boolean) {
                if(!withdrawn) parity?.receipt(scope,key,ids,dst,clip,x,y,native)
            }
            override fun terrainObservationGap() { parity?.observationGap() }
            override fun terrainDrawn(visibleGpu:Int,gpu:Int,canvasBatches:Int,canvasWarmHits:Int) {
                check(Looper.myLooper()==Looper.getMainLooper())
                if(!withdrawn) parity?.sealDraw(visibleGpu,gpu,canvasWarmHits)
                if(!withdrawn && visibleGpu>0 && gpu>=visibleGpu) {
                    visibleGpuDraws.set(visibleGpu)
                    gpuCompleted.countDown()
                }
                if(withdrawn && activeScope===withdrawnScope && gpu==0 && visibleGpu==0 && canvasBatches>0 && canvasWarmHits>0) {
                    fallbackWarmHits.set(canvasWarmHits)
                    warmAfterWithdraw.countDown()
                }
            }
            override fun retire(scope:Any) {
                parity?.retire(scope)
                if(!withdrawn) native.retire(scope)
                activeScope=null
                withdrawalSnapshot=null
            }
        }
        var activity:MainActivity?=null
        var installed=false
        try {
            phase?.invoke(StrictChunkWindowWitness.Phase.FIXTURE_LAUNCH)
            trace?.mark("install-fixture-on-main")
            onOwner(test) {
                EidolithFieldChunkFixture.install(ctx.packageName) { wrapper }
                installed=true
                trace?.observeStartup(ctx.applicationContext as Application)
            }
            trace?.mark("start-activity-sync")
            val live=test.startActivitySync(Intent(ctx,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
            activity=live
            val windowParity=if(parity!=null) {
                phase?.invoke(StrictChunkWindowWitness.Phase.FIELD_VIEW)
                trace?.mark("explicit-offscreen-export-window-pixelcopy")
                val field=onOwner(test) {
                    fun descend(v:View):View? {
                        if(v.javaClass.name=="com.shamelessabyss.vesperwake.Field" && v.isAttachedToWindow) return v
                        if(v is ViewGroup) for(i in 0 until v.childCount) descend(v.getChildAt(i))?.let { return it }
                        return null
                    }
                    checkNotNull(descend(live.window.decorView)) { "Live Field View absent" }
                }
                StrictChunkWindowWitness.qualify(test,live.window,field,parity,phase)
            } else null
            phase?.invoke(StrictChunkWindowWitness.Phase.VISIBLE_NATIVE_GATE)
            trace?.mark("await-visible-native-draw")
            check(gpuCompleted.await(18,TimeUnit.SECONDS)) {
                "No current immutable native chunk was drawn in the visible Field clip; nativeStatus=${native.lastNativeStatus}"
            }
            check(visibleGpuDraws.get()>0)
            phase?.invoke(StrictChunkWindowWitness.Phase.WARM_FALLBACK_GATE)
            trace?.mark("withdraw-on-main")
            onOwner(test) {
                check(!live.isDestroyed && !live.isFinishing && live.hasWindowFocus())
                val scope=checkNotNull(activeScope)
                native.retire(scope)
                val none=EidolithChunkDelta.Known(scope,emptyMap())
                withdrawalSnapshot=EidolithFieldChunkWorkerEndpoint.Snapshot(none,none,0)
                withdrawnScope=scope
                withdrawn=true
            }
            trace?.mark("await-warm-canvas")
            check(warmAfterWithdraw.await(8,TimeUnit.SECONDS)) { "The same warm Field did not fall back to Canvas" }
            trace?.mark("verify-final-focus-on-main")
            onOwner(test) {
                check(!live.isDestroyed && !live.isFinishing && live.hasWindowFocus())
            }
            check(fallbackWarmHits.get()>0)
            if(windowParity!=null) test.sendStatus(1,Bundle().apply { putString("stream","\n$windowParity\n") })
            return "EIDOLITH_LIVE_NATIVE_FIELD_TERRAIN_PASS: seed=8; visibleGpuDraws=${visibleGpuDraws.get()}; zero-GPU warm Canvas fallback hits=${fallbackWarmHits.get()}"
        } finally {
            trace?.mark("cleanup-on-main")
            onOwner(test) {
                try { native.close() }
                finally {
                    try { activity?.finish() }
                    finally {
                        try { trace?.releaseStartup() }
                        finally { if(installed) EidolithFieldChunkFixture.remove() }
                    }
                }
            }
            trace?.mark("cleanup-complete")
        }
    }

    /** Disposable emulator only. No process-wide dump, full thread names, messages or native inference. */
    private class StrictTimeline {
        private val stage=AtomicReference("enter")
        private val instrumentation=Thread.currentThread()
        private val main=Looper.getMainLooper().thread
        private val watchdog=Thread({
            try {
                Thread.sleep(35_000)
                snapshot(1)
                Thread.sleep(35_000)
                snapshot(2)
            } catch(_:InterruptedException) {
                // Successful or failed qualification completed before the remaining snapshots.
            }
        },"eidolith-strict-timeline").apply { isDaemon=true; start() }

        fun mark(value:String) {
            stage.set(value)
            Log.i(TAG,"EIDOLITH_FIELD_STRICT_STAGE: phase=$value")
        }

        private var startup:FirstWindowFrames?=null // Main only.
        fun observeStartup(app:Application) {
            check(Looper.myLooper()==Looper.getMainLooper())
            check(startup==null)
            startup=FirstWindowFrames(app)
        }

        fun releaseStartup() {
            startup?.close()
            startup=null
        }

        fun close() { watchdog.interrupt() }

        private fun snapshot(sample:Int) {
            val phase=stage.get()
            capture(sample,phase,"instrumentation",instrumentation)
            capture(sample,phase,"main",main)
        }

        private fun capture(sample:Int,phase:String,role:String,thread:Thread) {
            Log.i(TAG,"EIDOLITH_FIELD_STRICT_WATCH: sample=$sample phase=$phase role=$role state=${thread.state.name}")
            // Hashes/addresses, file contents, exception messages, values and user data are excluded.
            val frames=thread.stackTrace
            for(index in 0 until minOf(frames.size,8)) {
                val frame=frames[index]
                val name="${frame.className}.${frame.methodName}".take(156)
                if(name.matches(FRAME)) {
                    Log.i(TAG,"EIDOLITH_FIELD_STRICT_FRAME: sample=$sample role=$role index=$index method=$name")
                }
            }
        }

        private companion object {
            const val TAG="VesperEidStrict"
            val FRAME=Regex("[A-Za-z0-9_.\\$<>-]+")
        }
    }

    /** Test-only diagnostics. Deliveries may be dropped by Android; absent is not a zero. */
    private class FirstWindowFrames(private val app:Application):Application.ActivityLifecycleCallbacks {
        private var activity:MainActivity?=null
        private var window:Window?=null
        private var decor:View?=null
        private var count=0
        private var closed=false
        private val preDraw=android.view.ViewTreeObserver.OnPreDrawListener {
            Log.i(TAG,"EIDOLITH_FIELD_STARTUP: phase=initial-pre-draw")
            removePreDraw()
            true
        }
        private val listener=Window.OnFrameMetricsAvailableListener { _,data,dropped ->
            if(!closed && count<3) {
                val sample=++count
                fun metric(id:Int)=data.getMetric(id).coerceAtLeast(-1L)
                Log.i(TAG,"EIDOLITH_FIELD_FIRST_FRAME: sample=$sample dropped=$dropped first=${metric(FrameMetrics.FIRST_DRAW_FRAME)} " +
                    "total_ns=${metric(FrameMetrics.TOTAL_DURATION)} layout_ns=${metric(FrameMetrics.LAYOUT_MEASURE_DURATION)} " +
                    "draw_ns=${metric(FrameMetrics.DRAW_DURATION)} sync_ns=${metric(FrameMetrics.SYNC_DURATION)} " +
                    "issue_ns=${metric(FrameMetrics.COMMAND_ISSUE_DURATION)} swap_ns=${metric(FrameMetrics.SWAP_BUFFERS_DURATION)} " +
                    "gpu_ns=${if(Build.VERSION.SDK_INT>=31) metric(FrameMetrics.GPU_DURATION) else -1L}")
                if(count==3) removeMetricListener()
            }
        }

        init { app.registerActivityLifecycleCallbacks(this) }

        override fun onActivityPreCreated(value:Activity,saved:Bundle?) {
            if(closed || activity!=null || value !is MainActivity) return
            activity=value
            Log.i(TAG,"EIDOLITH_FIELD_STARTUP: phase=activity-pre-created")
        }
        override fun onActivityCreated(value:Activity,saved:Bundle?) {
            if(closed || activity!==value) return
            Log.i(TAG,"EIDOLITH_FIELD_STARTUP: phase=activity-created")
            val target=value.window
            target.addOnFrameMetricsAvailableListener(listener,Handler(Looper.getMainLooper()))
            window=target
            decor=target.decorView.also { it.viewTreeObserver.addOnPreDrawListener(preDraw) }
        }
        override fun onActivityResumed(value:Activity) {
            if(activity===value) Log.i(TAG,"EIDOLITH_FIELD_STARTUP: phase=activity-resumed")
        }
        override fun onActivityDestroyed(value:Activity) {
            if(activity===value) close()
        }
        override fun onActivityStarted(value:Activity) = Unit
        override fun onActivityPaused(value:Activity) = Unit
        override fun onActivityStopped(value:Activity) = Unit
        override fun onActivitySaveInstanceState(value:Activity,out:Bundle) = Unit

        private fun removePreDraw() {
            decor?.viewTreeObserver?.let { if(it.isAlive) it.removeOnPreDrawListener(preDraw) }
            decor=null
        }
        private fun removeMetricListener() {
            window?.removeOnFrameMetricsAvailableListener(listener)
            window=null
        }
        fun close() {
            if(closed) return
            closed=true
            try { removePreDraw() } finally {
                try { removeMetricListener() } finally {
                    app.unregisterActivityLifecycleCallbacks(this)
                    activity=null
                }
            }
        }
        private companion object { const val TAG="VesperEidStrict" }
    }

    /** Do not let a checked test failure escape the main Looper. */
    private fun <T> onOwner(test:Instrumentation,action:()->T):T {
        val result=AtomicReference<Result<T>>()
        test.runOnMainSync { result.set(runCatching(action)) }
        return checkNotNull(result.get()).getOrThrow()
    }

}
