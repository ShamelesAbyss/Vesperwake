// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.io.File

// Compile with core (or as a friend). Emit only resolved IDs to the art test.
// Four 8x8 chunks plus one cell on each side. Exercise both sides of x=0 and y=24.
fun main(args: Array<String>) {
    val terrain = PrismaTerrainBuffer()
    File(args.single()).outputStream().buffered().use { out ->
        for (horizontal in listOf(true, false)) for (edge in listOf(8, 9)) {
            for (along in listOf(4, 8, 9, 13)) {
                fun at(n: Int) = if (horizontal) along * 18 + n else n * 18 + along
                val cut = at(edge)
                val ore = at(17 - edge)
                out.write(cut % 18)
                out.write(cut / 18)
                out.write(ore % 18)
                out.write(ore / 18)
                val raw = IntArray(18 * 18) { Tile.STONE.ordinal }
                val appearance = ByteArray(raw.size)
                fun emit(open: Boolean, lit: Boolean, mineral: Boolean = true, placed: Boolean = false) {
                    raw[cut] = if (open) Tile.AIR.ordinal else Tile.STONE.ordinal
                    raw[ore] = if (mineral) Tile.LUMEN.ordinal else Tile.STONE.ordinal
                    appearance[ore] = OreVisibility.classify(ore % 18, ore / 18, placed,
                        { x, y -> Tile.entries[raw[y * 18 + x]] },
                        { _, _ -> false }, { x, y -> lit && y * 18 + x == cut })
                    val ids = terrain.prepare(raw, appearance)
                    val revealed = placed || (mineral && open && lit)
                    check(ids[ore] == (if (revealed) Tile.LUMEN else Tile.STONE).ordinal)
                    ids.forEach { out.write(it) }
                }
                emit(false, false, mineral = false) // plain stone reference
                emit(false, false)                 // concealed, identical art
                emit(true, false)                  // unlit cut
                emit(true, true)                   // reveal without another edit
                emit(true, false)                  // light gone
                emit(false, false)                 // restore stone
                emit(true, true)                   // single edit reveals ore across seam
                emit(false, true)                  // placement seals it again
                emit(false, false, placed = true)  // installed Lumen stays visible
            }
        }
    }
}
