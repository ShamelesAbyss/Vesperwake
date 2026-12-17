package com.shamelessabyss.vesperwake.core

fun main() {
    checkRegionDepth()
    val v = RegionBlueprint(42L)
    val signatures = mapOf(-129 to (-9 to 45), -128 to (-9 to 45), -1 to (-4 to 67),
        0 to (-3 to 68), 31 to (-1 to 59), 32 to (0 to 59), 127 to (9 to 33), 128 to (10 to 33))
    signatures.forEach { (x, expected) ->
        val c = v.column(x)
        check(c.surfaceY to c.moisture == expected)
    }
    val ids = listOf(RegionBlueprint.MIN_CHUNK, -31, -9, -4, -1, 0, 1, 4, 17, RegionBlueprint.MAX_CHUNK)
    var tested = 0
    for (seed in listOf(42L, 0L, -1L, Long.MIN_VALUE, Long.MAX_VALUE)) {
        val first = RegionBlueprint(seed)
        val reverse = RegionBlueprint(seed)
        val reference = ids.associateWith(first::chunk)
        for (id in ids.asReversed()) {
            val chunk = reverse.chunk(id)
            check(chunk == reference[id] && chunk.size == RegionBlueprint.CHUNK_COLUMNS)
            chunk.forEachIndexed { offset, c ->
                check(c.x == id * RegionBlueprint.CHUNK_COLUMNS + offset && reverse.chunkId(c.x) == id)
                check(c == reverse.column(c.x) && c.surfaceY in -19..37 && c.moisture in -100..100)
                if (c.x < RegionBlueprint.MAX_X) {
                    val next = reverse.column(c.x + 1)
                    check(kotlin.math.abs(next.surfaceY - c.surfaceY) <= 2)
                    check(kotlin.math.abs(next.moisture - c.moisture) <= 1)
                }
                tested++
            }
        }
    }
    check(v.chunk(0) != RegionBlueprint(43L).chunk(0))
    check(v.chunk(-1).last().x == -1 && v.chunk(0).first().x == 0)
    check(v.chunk(RegionBlueprint.MIN_CHUNK).first().x == RegionBlueprint.MIN_X)
    check(v.chunk(RegionBlueprint.MAX_CHUNK).last().x == RegionBlueprint.MAX_X)
    check(runCatching { v.chunk(Int.MAX_VALUE) }.exceptionOrNull() is IllegalArgumentException)
    check(runCatching { v.column(Int.MIN_VALUE) }.exceptionOrNull() is IllegalArgumentException)
    check(runCatching { RegionBlueprint(42, 2) }.exceptionOrNull() is IllegalArgumentException)
    println("REGION_BLUEPRINT_V1_PASS: $tested columns; pinned seed, seams, order, and bounds")
}

private fun checkRegionDepth() {
    val b = RegionBlueprint(42L)
    fun fromChunk(x: Int, y: Int): RegionBlueprint.Stratum {
        return b.depthChunk(b.chunkId(x), Math.floorDiv(y, 32))[Math.floorMod(y, 32) * 32 + Math.floorMod(x, 32)]
    }
    val pocket = RegionBlueprint.Stratum.LUMEN_POCKET
    val shelf = RegionBlueprint.Stratum.GLASS_SHELF
    val seams = listOf((0 to 23) to pocket, (-1 to 23) to pocket, (-128 to 27) to shelf, (-129 to 27) to shelf,
        (-151 to 32) to pocket, (-151 to 31) to pocket, (33 to 32) to shelf, (33 to 31) to shelf)
    for ((xy, expected) in seams) {
        val (x, y) = xy
        check(b.stratum(x, y) == expected && fromChunk(x, y) == expected) { "Seam at ($x, $y)" }
    }
    for (x in -257..257) {
        val s = b.column(x).surfaceY
        check(b.stratum(x, s - 1) == RegionBlueprint.Stratum.AIR)
        for (y in s..s + 3) check(b.stratum(x, y) == RegionBlueprint.Stratum.SILT)
        check(b.stratum(x, s + 4) == RegionBlueprint.Stratum.BEDROCK)
    }
    val corners = listOf(-1 to -1, 0 to 0, 1 to 1, -5 to 4,
        RegionBlueprint.MIN_CHUNK to RegionBlueprint.MIN_DEPTH_CHUNK,
        RegionBlueprint.MAX_CHUNK to RegionBlueprint.MAX_DEPTH_CHUNK)
    var count = 0
    for (seed in listOf(42L, 0L, Long.MIN_VALUE, Long.MAX_VALUE)) {
        val w = RegionBlueprint(seed)
        val first = corners.associateWith { (cx, cy) -> w.depthChunk(cx, cy) }
        val fresh = RegionBlueprint(seed)
        for ((cx, cy) in corners.asReversed()) {
            val cells = fresh.depthChunk(cx, cy)
            check(cells.size == 1_024 && cells == first[cx to cy])
            for (i in cells.indices) check(cells[i] == fresh.stratum(cx * 32 + i % 32, cy * 32 + i / 32))
            count += cells.size
        }
    }
    check(runCatching { b.depthChunk(0, RegionBlueprint.MAX_DEPTH_CHUNK + 1) }.exceptionOrNull() is IllegalArgumentException)
    check(runCatching { b.stratum(0, Int.MIN_VALUE) }.exceptionOrNull() is IllegalArgumentException)
    println("REGION_DEPTH_V1_PASS: $count cells; horizontal and vertical seams, row order, replay and bounds")
}
