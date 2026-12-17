package com.shamelessabyss.vesperwake.core

/** Preview sampler; deliberately separate from gameplay and legacy save generation. */
class RegionBlueprint(val seed: Long, val version: Int = VERSION) {
    enum class Belt { CINDER, GLOAM, VERDANT }
    enum class Stratum { AIR, SILT, BEDROCK, GLASS_SHELF, LUMEN_POCKET }
    data class Column(val x: Int, val surfaceY: Int, val moisture: Int, val belt: Belt)

    init { require(version == VERSION) { "Unsupported region blueprint version: $version" } }

    fun chunkId(x: Int): Int {
        require(x in MIN_X..MAX_X)
        return Math.floorDiv(x, CHUNK_COLUMNS)
    }

    fun chunk(id: Int): List<Column> {
        require(id in MIN_CHUNK..MAX_CHUNK)
        val first = id * CHUNK_COLUMNS
        return List(CHUNK_COLUMNS) { column(first + it) }
    }

    fun column(x: Int): Column {
        require(x in MIN_X..MAX_X)
        val surfaceY = 9 + sample(x, 128, 19L, 20) + sample(x, 512, 73L, 8)
        val moisture = sample(x, 256, 113L, 100)
        val belt = when {
            moisture <= -35 -> Belt.CINDER
            moisture >= 35 -> Belt.VERDANT
            else -> Belt.GLOAM
        }
        return Column(x, surfaceY, moisture, belt)
    }

    private fun sample(x: Int, spacing: Int, salt: Long, span: Int): Int {
        val i = Math.floorDiv(x, spacing)
        val offset = Math.floorMod(x, spacing)
        val a = knot(i, salt, span)
        val b = knot(i + 1, salt, span)
        return a + Math.floorDiv((b - a) * offset, spacing)
    }


    fun stratum(x: Int, y: Int): Stratum {
        require(y in MIN_Y..MAX_Y)
        return depthAt(x, y, column(x).surfaceY, sample(x, 96, 137L, 9))
    }

    /** Fixed 32×32 in row-major order; no neighbor loads and no mutable cache. */
    fun depthChunk(idX: Int, idY: Int): List<Stratum> {
        require(idX in MIN_CHUNK..MAX_CHUNK && idY in MIN_DEPTH_CHUNK..MAX_DEPTH_CHUNK)
        val firstX = idX * CHUNK_COLUMNS
        val firstY = idY * CHUNK_COLUMNS
        val columns = chunk(idX)
        val warp = IntArray(CHUNK_COLUMNS) { sample(firstX + it, 96, 137L, 9) }
        return List(CHUNK_COLUMNS * CHUNK_COLUMNS) { i ->
            val lx = i % CHUNK_COLUMNS
            depthAt(firstX + lx, firstY + i / CHUNK_COLUMNS, columns[lx].surfaceY, warp[lx])
        }
    }

    private fun depthAt(x: Int, y: Int, surface: Int, warp: Int): Stratum {
        val depth = y - surface
        if (depth < 0) return Stratum.AIR
        if (depth <= 3) return Stratum.SILT
        if (depth >= 14) {
            // The small ellipses stay within their lattice cell, not their sampled chunk.
            val gx = Math.floorDiv(x - 11, 37)
            val gy = Math.floorDiv(y - 17, 29)
            val key = (gx.toLong() shl 32) xor (gy.toLong() and 0xffff_ffffL)
            val m = mixed(key, 161L)
            val dx = x - (gx * 37 + 22 + (m % 15).toInt())
            val dy = y - (gy * 29 + 26 + ((m ushr 8) % 11).toInt())
            val rx = 6 + ((m ushr 16) % 4).toInt()
            val ry = 4 + ((m ushr 24) % 3).toInt()
            if (dx * dx * ry * ry + dy * dy * rx * rx <= rx * rx * ry * ry) return Stratum.LUMEN_POCKET
        }
        if (depth >= 18 && Math.floorMod(depth + warp, 31) <= 1) return Stratum.GLASS_SHELF
        return Stratum.BEDROCK
    }

    private fun knot(i: Int, salt: Long, span: Int): Int =
        (mixed(i.toLong(), salt) % (span * 2L + 1L)).toInt() - span

    private fun mixed(i: Long, salt: Long): Long {
        // Intentional signed 64-bit wrap. No float, platform hash, or mutable RNG.
        var z = seed xor salt xor (i * -7046029254386353131L)
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return (z xor (z ushr 31)) ushr 1
    }

    companion object {
        const val VERSION = 1
        const val CHUNK_COLUMNS = 32
        const val MIN_CHUNK = -32768
        const val MAX_CHUNK = 32767
        const val MIN_X = MIN_CHUNK * CHUNK_COLUMNS
        const val MIN_DEPTH_CHUNK = -4
        const val MAX_DEPTH_CHUNK = 15
        const val MIN_Y = MIN_DEPTH_CHUNK * CHUNK_COLUMNS
        const val MAX_Y = (MAX_DEPTH_CHUNK + 1) * CHUNK_COLUMNS - 1
        const val MAX_X = (MAX_CHUNK + 1) * CHUNK_COLUMNS - 1
    }
}
