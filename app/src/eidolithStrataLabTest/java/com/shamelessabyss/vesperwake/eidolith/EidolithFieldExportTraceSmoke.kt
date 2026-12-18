// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.os.Build
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.shamelessabyss.vesperwake.BuildConfig
import com.shamelessabyss.vesperwake.EidolithFieldChunkFixture
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Real Field JNI worker laps; intentionally no Activity, window, or FPS measurement. */
internal object EidolithFieldExportTraceSmoke {
    private const val QUALIFICATION_SOURCE = "ec3c237d9f5f267faebbea0387091e60a639da65"
    private const val COUNT = 33 // 1 cold + 32 warm, within normal 48-reference cap.
    private const val POLL_MS = 12L // Field endpoint cadence; quantizes fence observation.
    private const val PER_JOB_MS = 480L
    private const val JOB_BUDGET_MS = 10_000L
    private const val DRAIN_MS = 480L
    private val submitStages = listOf("destination", "terrain_queue", "atlas", "commands", "recording", "queue_submit")
    data class Outcome(val payload: JSONObject,val qualified:Boolean)

    fun verify(test:Instrumentation):Outcome {
        check(Looper.myLooper()!=Looper.getMainLooper())
        val context=test.targetContext
        check(BuildConfig.DEBUG && BuildConfig.EIDOLITH_FIELD_TERRAIN && BuildConfig.EIDOLITH_FIELD_EXPORT_TRACE &&
            EidolithFieldChunkFixture.nativeFixture(context.packageName))
        fun property(name:String) = ParcelFileDescriptor.AutoCloseInputStream(test.uiAutomation.executeShellCommand("getprop $name"))
            .bufferedReader().use { it.readText().trim() }
        check(property("ro.kernel.qemu")=="1" || property("ro.boot.qemu")=="1") {
            "Field export tracing requires a disposable emulator."
        }
        check(Build.SUPPORTED_ABIS.firstOrNull()=="x86_64") { "Only the hosted x86_64 QA ABI is permitted." }
        val apk=context.applicationInfo
        check(apk.splitSourceDirs.isNullOrEmpty())
        val digest=MessageDigest.getInstance("SHA-256")
        File(apk.sourceDir).inputStream().buffered().use { file ->
            val bytes=ByteArray(64*1024)
            while(true) {
                val n=file.read(bytes)
                if(n<0) break
                digest.update(bytes,0,n)
            }
        }
        val apkHash=digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val b=EidolithFieldNativeTerrain
        check(b.loaded)
        val bank=EidolithTerrainTileBank.prepare(context.assets).pixels()
        val descriptors=IntArray(64) { index -> if(index%5==4) -1 else (index*97+31)%240 }
        val rows=JSONArray()
        fun outcome(qualified:Boolean):Outcome = Outcome(JSONObject()
            .put("route","vulkan_owned_ahb_export").put("clock","boottime").put("base_commit",QUALIFICATION_SOURCE)
            .put("scope","hosted_disposable_qemu").put("apk_sha256",apkHash).put("samples",rows),qualified)
        fun row(index:Int,state:String):JSONObject = JSONObject()
            .put("seq",index).put("phase",if(index==0) "cold" else "warm").put("state",state)
        fun status(code:Int):String = when(code) {
            b.DEVICE_LOST -> "device_lost"
            b.OPEN_BUSY -> "busy"
            -1 -> "unsupported" // Native Field Unsupported, not a driver fault.
            else -> "driver_error"
        }
        val token=b.nativeOpen(1,1)
        if(token<=0) { rows.put(row(0,status(token.toInt()))); return outcome(false) }
        var ownerOpen=true
        var retired=false
        try {
            val overallDeadline=SystemClock.elapsedRealtime()+JOB_BUDGET_MS
            jobs@ for(index in 0 until COUNT) {
                if(Thread.currentThread().isInterrupted) { rows.put(row(index,"cancelled")); break }
                if(SystemClock.elapsedRealtime()>=overallDeadline) { rows.put(row(index,"timeout")); break }
                val timings = LongArray(submitStages.size) { -1L }
                val before=SystemClock.elapsedRealtimeNanos()
                val submitted=b.nativeTimedSubmit(token,if(index==0) bank else null,descriptors,timings)
                val returned=SystemClock.elapsedRealtimeNanos()
                if(submitted!=b.QUEUED_OR_READY) {
                    rows.put(row(index,status(submitted)))
                    if(submitted==b.DEVICE_LOST) ownerOpen=false
                    break
                }
                val deadline=minOf(overallDeadline,SystemClock.elapsedRealtime()+PER_JOB_MS)
                var observed:Long
                while(true) {
                    if(Thread.currentThread().isInterrupted) { rows.put(row(index,"cancelled"));break@jobs }
                    if(SystemClock.elapsedRealtime()>=deadline) { rows.put(row(index,"timeout"));break@jobs }
                    val poll=b.nativePoll(token)
                    if(poll==b.QUEUED_OR_READY) { observed=SystemClock.elapsedRealtimeNanos(); break }
                    if(poll!=b.PENDING) {
                        rows.put(row(index,status(poll)))
                        if(poll==b.DEVICE_LOST) ownerOpen=false
                        break@jobs
                    }
                    SystemClock.sleep(POLL_MS)
                }
                if(observed/1_000_000>=deadline) { rows.put(row(index,"timeout")); break }
                val handle=b.nativeTake(token)
                val taken=SystemClock.elapsedRealtimeNanos()
                if(handle==null) { rows.put(row(index,"driver_error")); break }
                handle.close() // this fixture does not exercise Android window wrapping/draw
                if(taken/1_000_000>=deadline) { rows.put(row(index,"timeout")); break }
                if (timings.any { it < 0 } || timings.sum() > returned - before) {
                    rows.put(row(index,"driver_error")); break
                }
                val cpuStages = JSONObject()
                for (i in submitStages.indices) cpuStages.put(submitStages[i], timings[i])
                rows.put(row(index,"ready").put("submit_cpu_ns",cpuStages).put("before_submit_ns",before).put("submit_return_ns",returned)
                    .put("fence_seen_ns",observed).put("take_return_ns",taken))
            }
        } finally {
            if(ownerOpen) {
                val until=SystemClock.elapsedRealtime()+DRAIN_MS
                var closed:Int
                do {
                    closed=b.nativeClose(token)
                    if(closed!=b.PENDING || SystemClock.elapsedRealtime()>=until) break
                    SystemClock.sleep(POLL_MS)
                } while(true)
                retired=closed==b.CLOSED
                if(closed!=b.CLOSED && closed!=b.DEVICE_LOST) b.nativeQuarantine(token)
            }
        }
        return outcome(retired && rows.length()==COUNT && rows.getJSONObject(COUNT-1).getString("state")=="ready")
    }
}
