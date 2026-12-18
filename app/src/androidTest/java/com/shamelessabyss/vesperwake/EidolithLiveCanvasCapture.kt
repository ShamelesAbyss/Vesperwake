// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.os.Bundle
import com.shamelessabyss.vesperwake.core.EidolithViewportWire
import com.shamelessabyss.vesperwake.core.OreVisibility
import com.shamelessabyss.vesperwake.core.PrismaTerrainBuffer
import com.shamelessabyss.vesperwake.core.Tile
import java.io.File

/** Observes the existing drawn witness; never launches, moves, mines, saves or edits the expedition. */
internal object EidolithLiveCanvasCapture {
    private const val previewPackage = "com.shamelessabyss.vesperwake.preview.prisma"
    private const val evidenceDir = "eidolith-live-canvas"

    fun write(instrument: Instrumentation, label: String, drawn: DrawnPrisma) {
        check(BuildConfig.DEBUG && instrument.targetContext.packageName == previewPackage)
        require(label == "before" || label == "after")
        check(drawn.tick >= 0 && drawn.terrainEpoch >= 0 && drawn.terrainBatches > 0)
        val (left, top, cols, rows, tiles, ore) = checkNotNull(drawn.canvasRaster) {
            "No attached Canvas raster for $label at tick ${drawn.tick}"
        }.invoke()
        check(cols in 1..96 && rows in 1..64) { "Live Canvas viewport out of proof bounds" }
        check(tiles.size == cols * rows && ore.size == tiles.size)
        val expected = canvasMaterials(tiles, ore)
        check(expected.any { it != 0.toByte() })
        val packet = EidolithViewportWire().prepare(left, top, cols, rows, tiles, ore).snapshot()
        check(packet.size == 16 + 2 * cols * rows)
        val dir = File(instrument.targetContext.cacheDir, evidenceDir)
        check(dir.isDirectory || dir.mkdir())
        File(dir, "$label.edl1").writeBytes(packet)
        File(dir, "$label.canvas").writeBytes(expected)
        File(dir, "$label.txt").writeText(
            "${drawn.tick} ${drawn.terrainEpoch} $left $top $cols $rows ${drawn.terrainBatches}\n",
        )
        instrument.sendStatus(1, Bundle().apply { putString("stage", "EIDOLITH_LIVE_CANVAS_CAPTURE_$label") })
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
