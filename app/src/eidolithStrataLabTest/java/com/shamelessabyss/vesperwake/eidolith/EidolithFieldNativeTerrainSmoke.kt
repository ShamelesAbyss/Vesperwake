// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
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
    fun verify(test:Instrumentation,ownerPhysicalFold:Boolean=false, sameChunkHwui:Boolean=false):String {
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
        val prefs=ctx.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        check(!prefs.contains("active") && checkNotNull(ctx.filesDir.list()).none { file ->
            WorldSlot.entries.any { file.startsWith(it.basename) }
        }) { "Native Field proof requires fresh disposable app data" }
        val slot=EidolithFieldChunkFixture.SLOT
        val seed=Sandbox.begin(EidolithFieldChunkFixture.SEED)
        repeat(20) { seed.tick() }
        Files.write(ctx.filesDir.toPath().resolve(slot.basename),seed.encode(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)
        check(prefs.edit().putString("active",slot.name).commit())
        val native=EidolithFieldNativeEndpoint(ctx,artEpoch=1)
        val sameChunk=if(sameChunkHwui) EidolithSameChunkHwui() else null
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
            override fun lookup(scope:Any,chunkKey:Long,canonical:IntArray):Bitmap? {
                if(withdrawn) return null
                val bitmap=native.lookup(scope,chunkKey,canonical)
                return if(sameChunk==null) bitmap else sameChunk.lookup(scope,chunkKey,canonical,bitmap)
            }
            override fun terrainChunkDrawn(scope:Any,key:Long,ids:IntArray,dst:Rect,clip:Rect,
                                           windowX:Int,windowY:Int,native:Boolean) {
                if(!withdrawn) sameChunk?.receipt(scope,key,ids,dst,clip,windowX,windowY,native)
            }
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
        onOwner(test) { EidolithFieldChunkFixture.install(ctx.packageName) { wrapper } }
        try {
            val live=test.startActivitySync(Intent(ctx,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
            activity=live
            val hwui=sameChunk?.qualify(test,live.window)
            if(hwui!=null) test.sendStatus(1,Bundle().apply { putString("stage",hwui) })
            check(gpuCompleted.await(18,TimeUnit.SECONDS)) {
                "No current immutable native chunk was drawn in the visible Field clip; nativeStatus=${native.lastNativeStatus}"
            }
            check(visibleGpuDraws.get()>0)
            onOwner(test) {
                check(!live.isDestroyed && !live.isFinishing && live.hasWindowFocus())
                val scope=checkNotNull(activeScope)
                native.retire(scope)
                val none=EidolithChunkDelta.Known(scope,emptyMap())
                withdrawalSnapshot=EidolithFieldChunkWorkerEndpoint.Snapshot(none,none,0)
                withdrawnScope=scope
                withdrawn=true
            }
            check(warmAfterWithdraw.await(8,TimeUnit.SECONDS)) { "The same warm Field did not fall back to Canvas" }
            onOwner(test) {
                check(!live.isDestroyed && !live.isFinishing && live.hasWindowFocus())
            }
            check(fallbackWarmHits.get()>0)
            return "EIDOLITH_LIVE_NATIVE_FIELD_TERRAIN_PASS: seed=8; visibleGpuDraws=${visibleGpuDraws.get()}; zero-GPU warm Canvas fallback hits=${fallbackWarmHits.get()}"
        } finally {
            onOwner(test) {
                native.close()
                activity?.finish()
                EidolithFieldChunkFixture.remove()
            }
        }
    }

    /** Do not let a checked test failure escape the main Looper. */
    private fun <T> onOwner(test:Instrumentation,action:()->T):T {
        val result=AtomicReference<Result<T>>()
        test.runOnMainSync { result.set(runCatching(action)) }
        return checkNotNull(result.get()).getOrThrow()
    }

}
