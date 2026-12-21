// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    // 540 px, 216 dpi. The old 42% arrival allowance drew into Market.
    check(stackArrival(540,1.35f,388.8f,14f))
    check(!stackArrival(988,1.35f,461.7f,20f))
    for (scale in listOf(1f,1.35f,2f,2.625f,3f)) for (width in 300..1280 step 5) {
        val px = (width*scale).toInt()
        val panel = minOf(px-8*scale, maxOf(288*scale, minOf(342*scale,px*.47f)))
        for (label in 5..28) if (!stackArrival(px,scale,panel,label.toFloat())) {
            check(px-10*scale-label*10*scale-4*scale >= panel+4*scale)
        }
    }
    val cache = PublishedTerrain()
    val expected = PrismaTerrainBuffer()
    for (n in listOf(1, 63, 64, 65, 981, 2048, 16384)) {
        val tiles = IntArray(n) { it % 5 }
        val native = ByteArray(n + 3) { (it % 5).toByte() }
        check(FieldTerrain.classicOverride(tiles, native, n) == null)
        val before = tiles.last()
        native[n-1] = if (before == Tile.LUMEN.ordinal) 0 else Tile.LUMEN.ordinal.toByte()
        check(FieldTerrain.classicOverride(tiles, native, n-1) == null)
        check(FieldTerrain.classicOverride(tiles, ByteArray(0), n) == null)
        val unique = checkNotNull(FieldTerrain.classicOverride(tiles, native, n))
        val saved = unique.last()
        native.fill(0x7f)
        check(unique.last() == saved && saved != before && tiles.last() == before)
        val hidden = ByteArray(n)
        val exposed = ByteArray(n) { OreVisibility.NATURAL }
        val installed = ByteArray(n) { OreVisibility.INSTALLED }
        for (state in listOf(tiles, unique, tiles.copyOf())) {
            for (appearance in listOf(hidden, exposed, installed, hidden)) {
                val want = expected.prepare(state, appearance)
                val first = cache.read(state, appearance)
                check(first.contentEquals(want))
                repeat(240) { check(cache.read(state, appearance) === first) }
                check(runCatching { cache.read(state, ByteArray(n-1)) }.isFailure)
                check(cache.read(state, appearance).contentEquals(want))
            }
        }
    }
    check(cache.hits == 84L*241 && cache.fills == 84L)
    println("Field terrain passed ${cache.hits} reuses, ${cache.fills} refreshed masks, partial and delayed classic reads")
}
