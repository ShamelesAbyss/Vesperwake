// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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
import java.util.concurrent.atomic.AtomicReference

/** Actual MainActivity→Field→TerrainSpritePainter delivery, but no pretend Vulkan bitmap. */
internal object EidolithFieldChunkBindingSmoke {
    fun verify(test:Instrumentation):String {
        val ctx=test.targetContext
        check(EidolithFieldChunkFixture.cpuFixture(ctx.packageName))
        fun property(name:String)=ParcelFileDescriptor.AutoCloseInputStream(test.uiAutomation.executeShellCommand("getprop $name"))
            .bufferedReader().use { it.readText().trim() }
        check(property("ro.kernel.qemu")=="1" || property("ro.boot.qemu")=="1")
        val prefs=ctx.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        check(!prefs.contains("active") && checkNotNull(ctx.filesDir.list()).none { file ->
            WorldSlot.entries.any { file.startsWith(it.basename) }
        }) { "Field chunk proof only runs against fresh, disposable preview storage" }
        val slot=EidolithFieldChunkFixture.SLOT
        val seed=Sandbox.begin(EidolithFieldChunkFixture.SEED)
        repeat(20) { seed.tick() }
        Files.write(ctx.filesDir.toPath().resolve(slot.basename),seed.encode(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)
        check(prefs.edit().putString("active",slot.name).commit())
        val prepared=CountDownLatch(1)
        val visited=CountDownLatch(1)
        val error=AtomicReference<Throwable?>()
        var activity:MainActivity?=null
        val endpoint=object:EidolithFieldChunkWorkerEndpoint {
            private var current:Any?=null
            private var state:EidolithFieldChunkWorkerEndpoint.Snapshot?=null
            private var offered=false
            override fun begin(scope:Any) {
                check(Looper.myLooper()==Looper.getMainLooper() && current==null)
                current=scope
                offered=false
                val empty=EidolithChunkDelta.Known(scope,emptyMap())
                state=EidolithFieldChunkWorkerEndpoint.Snapshot(empty,empty,1)
            }
            override fun snapshot(scope:Any):EidolithFieldChunkWorkerEndpoint.Snapshot {
                check(current===scope)
                return checkNotNull(state)
            }
            override fun prepared(scope:Any,delta:EidolithChunkDelta.Plan) {
                check(current===scope && Looper.myLooper()==Looper.getMainLooper())
                val upload=delta.uploads.singleOrNull() ?: return
                check(upload.descriptor.size==64 && upload.descriptor.any { it>=0 })
                // Preserve exact pending identity; we don't fabricate a prepared texture.
                state=EidolithFieldChunkWorkerEndpoint.Snapshot(checkNotNull(state).resident,
                    EidolithChunkDelta.Known(scope,mapOf(upload.chunk to upload.descriptor)),0)
                offered=true
                prepared.countDown()
            }
            override fun failed(scope:Any,failure:Throwable) {
                check(current===scope)
                error.set(failure)
                prepared.countDown()
                visited.countDown()
            }
            override fun lookup(scope:Any,chunkKey:Long,canonical:IntArray):Bitmap? {
                check(current===scope && Looper.myLooper()==Looper.getMainLooper())
                if(offered && canonical.any { it>=0 }) visited.countDown()
                // No native image resident. Actual TerrainSpritePainter must run Canvas.
                return null
            }
            override fun retire(scope:Any) {
                check(current===scope && Looper.myLooper()==Looper.getMainLooper())
                current=null
                state=null
                offered=false
            }
        }
        test.runOnMainSync { EidolithFieldChunkFixture.install(ctx.packageName) { endpoint } }
        try {
            activity=test.startActivitySync(Intent(ctx,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
            check(prepared.await(12,TimeUnit.SECONDS)) { "No live Field plans reached the isolated worker endpoint" }
            error.get()?.let { throw it }
            check(visited.await(6,TimeUnit.SECONDS)) { "TerrainSpritePainter was never reached with an exact descriptor" }
            error.get()?.let { throw it }
            return "EIDOLITH_LIVE_FIELD_CHUNK_CANVAS_FALLBACK_PASS: seed=8; one bounded plan; actual field draw deliberately used Canvas"
        } finally {
            test.runOnMainSync { activity?.finish(); EidolithFieldChunkFixture.remove() }
        }
    }
}
