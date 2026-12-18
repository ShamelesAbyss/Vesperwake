// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import com.shamelessabyss.vesperwake.EidolithFieldChunkFixture
import com.shamelessabyss.vesperwake.EidolithFieldChunkWorkerEndpoint
import com.shamelessabyss.vesperwake.MainActivity
import com.shamelessabyss.vesperwake.core.EidolithChunkDelta
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Actual MainActivity and visible terrain draw on the separately packaged, explicitly authorized instrumentation backend. */
internal object EidolithFieldNativeTerrainSmoke {
    fun verify(test:Instrumentation,ownerPhysicalFold:Boolean=false):String {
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
        test.sendStatus(1,Bundle().apply {
            putString("stage",if(qemu) "eidolith-field-disposable-qemu" else "eidolith-field-owner-physical-fold")
        })
        val trace=if(qemu) StrictTimeline() else null
        try { return verifyLive(test,ctx,trace) }
        finally { trace?.close() }
    }

    private fun verifyLive(test:Instrumentation,ctx:Context,trace:StrictTimeline?):String {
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
        val gpuCompleted=CountDownLatch(1)
        val warmAfterWithdraw=CountDownLatch(1)
        val visibleGpuDraws=AtomicInteger()
        val fallbackWarmHits=AtomicInteger()
        var activeScope:Any?=null // UI only.
        var withdrawn=false
        var withdrawnScope:Any?=null
        var withdrawalSnapshot:EidolithFieldChunkWorkerEndpoint.Snapshot?=null
        val wrapper=object:EidolithFieldChunkWorkerEndpoint {
            override fun begin(scope:Any) {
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
            override fun lookup(scope:Any,chunkKey:Long,canonical:IntArray):Bitmap? =
                if(withdrawn) null else native.lookup(scope,chunkKey,canonical)
            override fun terrainDrawn(visibleGpu:Int,gpu:Int,canvasBatches:Int,canvasWarmHits:Int) {
                check(Looper.myLooper()==Looper.getMainLooper())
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
                if(!withdrawn) native.retire(scope)
                activeScope=null
                withdrawalSnapshot=null
            }
        }
        var activity:MainActivity?=null
        var installed=false
        try {
            trace?.mark("install-fixture-on-main")
            onOwner(test) {
                EidolithFieldChunkFixture.install(ctx.packageName) { wrapper }
                installed=true
            }
            trace?.mark("start-activity-sync")
            val live=test.startActivitySync(Intent(ctx,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
            activity=live
            trace?.mark("await-visible-native-draw")
            check(gpuCompleted.await(18,TimeUnit.SECONDS)) {
                "No current immutable native chunk was drawn in the visible Field clip; nativeStatus=${native.lastNativeStatus}"
            }
            check(visibleGpuDraws.get()>0)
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
            return "EIDOLITH_LIVE_NATIVE_FIELD_TERRAIN_PASS: seed=8; visibleGpuDraws=${visibleGpuDraws.get()}; zero-GPU warm Canvas fallback hits=${fallbackWarmHits.get()}"
        } finally {
            trace?.mark("cleanup-on-main")
            onOwner(test) {
                try { native.close() }
                finally {
                    try { activity?.finish() }
                    finally { if(installed) EidolithFieldChunkFixture.remove() }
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

    /** Do not let a checked test failure escape the main Looper. */
    private fun <T> onOwner(test:Instrumentation,action:()->T):T {
        val result=AtomicReference<Result<T>>()
        test.runOnMainSync { result.set(runCatching(action)) }
        return checkNotNull(result.get()).getOrThrow()
    }

}
