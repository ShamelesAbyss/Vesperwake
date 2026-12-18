// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.content.res.AssetManager
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank

/** Real Vulkan hardware-buffer exports; no mapping of GPU-only storage. */
internal object EidolithExportTerrainSmoke {
    private const val MARKER="EIDOLITH_ANDROID_AHB_EXPORT_TERRAIN"
    const val PASS="EIDOLITH_ANDROID_AHB_EXPORT_TERRAIN_PASS: 442368 exact premultiplied RGBA bytes; 1 cold atlas upload, 2 warm reuses after producer retirement"

    fun verify(surface:Surface,assets:AssetManager,progress:(String)->Unit):String {
        check(Looper.myLooper()!=Looper.getMainLooper() && surface.isValid)
        if(Build.VERSION.SDK_INT<29) return "${MARKER}_UNSUPPORTED"
        val b=EidolithAhbBridge
        progress("terrain_preparing_canonical_atlas")
        val bank=EidolithTerrainTileBank.prepare(assets).pixels()
        val first=terrainCopyWitnessDescriptors()
        val second=IntArray(64) { i -> if(i%4==0) 239-i else -1 }
        val third=IntArray(64) { i -> if(i%3==1) -1 else (i*73+9)%240 }
        val jobs=arrayOf(first,second,third)
        check(jobs.all { ids -> ids.any { it == -1 } && ids.any { it >= 0 } })
        check(!first.contentEquals(second) && !first.contentEquals(third) && !second.contentEquals(third))
        val handles=ArrayList<HardwareBuffer>(3)
        var opened=false
        try {
            progress("terrain_opening_vulkan")
            when(val status=b.nativeExportTerrainOpen(surface)) {
                0 -> return "${MARKER}_UNSUPPORTED"
                1 -> opened=true
                else -> error("Export terrain initialization failed: $status")
            }
            jobs.forEachIndexed { index, ids ->
                progress("terrain_submit_${index+1}")
                when(val status=b.nativeBenchSubmit(if(index==0) bank else null, ids)) {
                    0 -> { check(index==0) { "Warm export lost capability that passed cold." }; return "${MARKER}_UNSUPPORTED" }
                    1 -> Unit
                    -3 -> { opened=false; error("Export terrain device was lost.") }
                    else -> error("Export terrain submission failed: $status")
                }
                progress("terrain_waiting_fence_${index+1}")
                val stop=SystemClock.elapsedRealtime()+900
                while(true) {
                    when(val polled=b.nativeExportTerrainPoll()) {
                        1 -> break
                        0 -> check(SystemClock.elapsedRealtime()<stop) { "Export terrain fence timed out." }
                        -3 -> { opened=false; error("Export terrain device was lost.") }
                        else -> error("Export terrain fence failed: $polled")
                    }
                    SystemClock.sleep(2)
                }
                handles += checkNotNull(b.nativeExportTerrainTake())
                check(b.nativeExportTerrainTake()==null) { "Duplicate exported Java handle" }
                check(b.nativeExportTerrainStats(index)) { "Expected one exact source upload and $index completed warm reuses" }
            }
            progress("terrain_retiring_producer")
            val drain=b.nativeBenchClose(false)
            if(drain!=0) opened=false
            check(drain==1) { "Export terrain producer did not retire cleanly" }
            // Every Java reference survives later GPU jobs and native teardown.
            // Android readback via Graphic Buffer -> Hardware Bitmap -> software.
            progress("terrain_android_readback_after_retirement")
            val checked=handles.zip(jobs.toList()).map { (handle,ids) ->
                qualifyTerrainCopyWitness(handle,bank,ids)
            }
            check(checked.size==3 && checked.all { it==192*192*4 })
            return listOf(
                "${MARKER}_COLD: ${checked[0]} exact bytes",
                "${MARKER}_WARM_1: ${checked[1]} exact bytes",
                "${MARKER}_WARM_2: ${checked[2]} exact bytes",
                PASS,
            ).joinToString("\n")
        } finally {
            handles.forEach(HardwareBuffer::close)
            if(opened) {
                val stop=SystemClock.elapsedRealtime()+350
                var drained:Int
                do {
                    drained=b.nativeBenchClose(false)
                    if(drained!=0 || SystemClock.elapsedRealtime()>=stop) break
                    SystemClock.sleep(2)
                } while(true)
                if(drained==0) b.nativeBenchClose(true)
            }
        }
    }
}
