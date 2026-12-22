// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Idle WLD1 receipt only. Rust has already committed the offering and salvage. */
internal object NightfallLoot {
    fun read(p: IntArray?): String? {
        if (p == null || p.size != 28 || p[0] != 0x574c4431 || p[14] != 0 || p[26] == 90) return null
        val id = (p[22] ushr 5) and 15
        if (id == 11) return "Relic kept · Pack full · 1 offering stone returned"
        if (id !in 1..10 || p[12] and (1 shl (id - 1)) == 0) return null
        return when (id) {
            1 -> "Marsh Seal · 3 moss"
            2 -> "Bell Tongue · 3 copper ore"
            3 -> "Tide Silk · 1 moss, 2 Lumen"
            4 -> "Quill · 4 Lumen"
            5 -> "Crucible · 2 iron"
            6 -> "Abyss Lens · 2 moss, 1 Lumen"
            7 -> "Void Chord · 2 Lumen, 1 copper ore"
            8 -> "Golden Marrow · 4 moss"
            9 -> "Star Mantle · 3 Lumen, 1 iron"
            else -> "Oracle Glass · 2 Lumen, 1 copper ore, 1 iron"
        }
    }
}
