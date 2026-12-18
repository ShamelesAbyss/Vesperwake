// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import com.shamelessabyss.vesperwake.core.EidolithViewportWire
import com.shamelessabyss.vesperwake.core.OreVisibility
import com.shamelessabyss.vesperwake.core.PrismaTerrainBuffer
import com.shamelessabyss.vesperwake.core.Tile
import java.io.File
import java.lang.reflect.Field
import java.util.concurrent.atomic.AtomicReference

/** Observes the existing drawn witness; never launches, moves, mines, saves or edits the expedition. */
internal object EidolithLiveCanvasCapture {
    private const val previewPackage = "com.shamelessabyss.vesperwake.preview.prisma"
    private const val evidenceDir = "eidolith-live-canvas"

    private class Members(type: Class<*>, vararg names: String) {
        private val fields = names.associateWith { name ->
            type.getDeclaredField(name).apply { isAccessible = true }
        }

        private fun field(name: String): Field = fields.getValue(name)
        fun any(obj: Any, name: String): Any = checkNotNull(field(name).get(obj)) { "Missing frame field: $name" }
        fun int(obj: Any, name: String): Int = field(name).getInt(obj)
        fun long(obj: Any, name: String): Long = field(name).getLong(obj)
        fun double(obj: Any, name: String): Double = field(name).getDouble(obj)
    }

    private data class Snapshot(val packet: ByteArray, val expected: ByteArray, val metadata: String)

    fun write(instrument: Instrumentation, field: View, label: String, firstTick: Long, expectedEpoch: Long) {
        check(BuildConfig.DEBUG && instrument.targetContext.packageName == previewPackage)
        require(label == "before" || label == "after")
        require(firstTick >= 0 && expectedEpoch >= 0)
        val latest = field.javaClass.getDeclaredField("latest").apply { isAccessible = true }
        var frameMembers: Members? = null
        var areaMembers: Members? = null
        repeat(120) {
            var accepted: Snapshot? = null
            instrument.runOnMainSync {
                if (!field.isShown || !field.hasWindowFocus()) return@runOnMainSync
                val drawn = (field.getTag(R.id.vesper_prisma_proof) as? AtomicReference<*>)?.get()
                    as? DrawnPrisma ?: return@runOnMainSync
                if (drawn.tick < firstTick || drawn.terrainEpoch != expectedEpoch || drawn.terrainBatches <= 0)
                    return@runOnMainSync
                // The DrawnPrisma tag is set at the end of the actual Canvas renderer.
                // Only accept the latest immutable worker frame if it still agrees.
                val frame = latest.get(field) ?: return@runOnMainSync
                val members = frameMembers ?: Members(
                    frame.javaClass, "clockTicks", "rasterEpoch", "x", "y", "area", "left", "top", "cells", "oreAppearance",
                ).also { frameMembers = it }
                if (members.long(frame, "clockTicks") != drawn.tick ||
                    members.long(frame, "rasterEpoch") != drawn.terrainEpoch ||
                    members.double(frame, "x") != drawn.x || members.double(frame, "y") != drawn.y
                ) return@runOnMainSync

                val area = members.any(frame, "area")
                val dims = areaMembers ?: Members(area.javaClass, "cols", "rows").also { areaMembers = it }
                val cols = dims.int(area, "cols")
                val rows = dims.int(area, "rows")
                check(cols in 1..96 && rows in 1..64) { "Live Canvas viewport out of proof bounds" }
                val left = members.int(frame, "left")
                val top = members.int(frame, "top")
                // Published canvases reuse only immutable raster arrays. Make explicit
                // defensive copies so the bridge and oracle own their inputs.
                val tiles = (members.any(frame, "cells") as IntArray).copyOf()
                val ore = (members.any(frame, "oreAppearance") as ByteArray).copyOf()
                check(tiles.size == cols * rows && ore.size == tiles.size)
                val expected = canvasMaterials(tiles, ore)
                check(expected.any { it != 0.toByte() })
                val packet = EidolithViewportWire().prepare(left, top, cols, rows, tiles, ore).snapshot()
                check(packet.size == 16 + 2 * cols * rows)
                accepted = Snapshot(
                    packet, expected,
                    "${drawn.tick} ${drawn.terrainEpoch} $left $top $cols $rows ${drawn.terrainBatches}\n",
                )
            }
            val sample = accepted
            if (sample != null) {
                val dir = File(instrument.targetContext.cacheDir, evidenceDir)
                check(dir.isDirectory || dir.mkdir())
                File(dir, "$label.edl1").writeBytes(sample.packet)
                File(dir, "$label.canvas").writeBytes(sample.expected)
                File(dir, "$label.txt").writeText(sample.metadata)
                instrument.sendStatus(1, Bundle().apply { putString("stage", "EIDOLITH_LIVE_CANVAS_CAPTURE_$label") })
                return
            }
            SystemClock.sleep(19)
        }
        error("No matching attached Canvas witness for $label (minimum tick $firstTick, epoch $expectedEpoch)")
    }

    private fun canvasMaterials(tiles: IntArray, ore: ByteArray): ByteArray {
        val appearance = PrismaTerrainBuffer().prepare(tiles, ore)
        return ByteArray(tiles.size) { i ->
            when (Tile.entries[appearance[i]]) {
                Tile.AIR -> 0
                Tile.MOSS -> 1
                Tile.EARTH -> 2
                Tile.STONE -> 3
                Tile.BEDROCK -> 4
                Tile.LUMEN -> when (ore[i]) {
                    OreVisibility.NATURAL -> 5
                    OreVisibility.INSTALLED -> 6
                    else -> error("Canvas oracle exposed concealed Lumen")
                }
            }
        }
    }
}
