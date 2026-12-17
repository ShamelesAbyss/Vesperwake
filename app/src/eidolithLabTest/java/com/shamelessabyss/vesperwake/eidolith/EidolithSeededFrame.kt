// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import com.shamelessabyss.vesperwake.core.CaveLight
import com.shamelessabyss.vesperwake.core.EidolithViewportWire
import com.shamelessabyss.vesperwake.core.OreVisibility
import com.shamelessabyss.vesperwake.core.PrismaTerrainBuffer
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Disposable generated terrain, compared against the Kotlin presentation rules. */
internal object EidolithSeededFrame {
    fun verify(): String {
        val world = Sandbox(0xE1D0117L) // In-memory only: no activity, slot, or save IO.
        val left = -31
        val top = -3
        val width = 64
        val height = 48
        val cells = width * height
        val light = CaveLight.sample(world, left, top, width, height, placedOnly = true)
        val tiles = IntArray(cells) { i -> world.tile(left + i % width, top + i / width).ordinal }
        val ore = ByteArray(cells) { i -> OreVisibility.appearance(world, light, left + i % width, top + i / width) }
        val hiddenCount = tiles.indices.count { tiles[it] == Tile.LUMEN.ordinal && ore[it] == OreVisibility.HIDDEN }
        check(hiddenCount > 0) { "Seeded viewport must contain hidden Lumen" }
        check(tiles.any { it == Tile.AIR.ordinal }) { "Seeded viewport must contain air" }
        val kotlinTerrain = PrismaTerrainBuffer().prepare(tiles, ore)
        val expected = IntArray(cells) { i ->
            when (Tile.entries[kotlinTerrain[i]]) {
                Tile.AIR -> 0
                Tile.MOSS -> 1
                Tile.EARTH -> 2
                Tile.STONE -> 3
                Tile.BEDROCK -> 4
                Tile.LUMEN -> when (ore[i]) {
                    OreVisibility.NATURAL -> 5
                    OreVisibility.INSTALLED -> 6
                    else -> error("Kotlin material oracle exposed hidden Lumen at cell $i")
                }
            }
        }
        val wire = EidolithViewportWire().prepare(left, top, width, height, tiles, ore).snapshot()
        val input = ByteBuffer.allocateDirect(wire.size).put(wire).apply { flip() }
        val output = ByteBuffer.allocateDirect(EidolithJniLab.MAX_OUTPUT_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        val written = EidolithJniLab.prepare(input.asReadOnlyBuffer(), output)
        val draws = expected.count { it != 0 }
        check(draws > 0)
        check(written == 34 + cells + 2 * draws) { "Seeded EDF1 byte count: $written, draws: $draws" }

        fun u16(at: Int) = output.getShort(at).toInt() and 0xffff
        check((0..3).map { output.get(it).toInt().toChar() }.joinToString("") == "EDF1")
        check(u16(4) == width && u16(6) == height && output.getInt(8) == left && output.getInt(12) == top)
        check(u16(16) == cells && u16(18) == draws)
        for (i in expected.indices) {
            check(output.get(34 + i).toInt() == expected[i]) { "Seeded EDF1 material mismatch at cell $i" }
        }
        var packed = 0
        for (material in 1..6) {
            check(u16(20 + (material - 1) * 2) == packed) { "Bad EDF1 batch start for $material" }
            for (i in expected.indices) {
                if (expected[i] != material) continue
                check(u16(34 + cells + packed * 2) == i) { "Bad EDF1 draw index for material $material at $packed" }
                packed++
            }
        }
        check(u16(32) == draws && packed == draws)
        return "$cells cells, $draws draw indices, $hiddenCount camouflaged Lumen"
    }
}
