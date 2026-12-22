// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * Pair the legacy field projection with a Rust viewport sampled in the same
 * world-lane turn. Normally they match, so no second tile array is retained.
 * A mismatch must survive the next scratch fill and a delayed display callback.
 */
object FieldTerrain {
    fun classicOverride(projected: IntArray, scratch: ByteArray, count: Int): IntArray? {
        require(projected.size in 1..16384)
        if (count != projected.size || count > scratch.size) return null
        for (i in projected.indices) {
            if ((scratch[i].toInt() and 255) != projected[i]) {
                return IntArray(count) { scratch[it].toInt() and 255 }
            }
        }
        return null
    }
}

/**
 * Only for immutable published arrays. The contents of a returned buffer
 * are valid through this draw. Mutable callers still use PrismaTerrainBuffer.
 */
class PublishedTerrain {
    private val scratch = PrismaTerrainBuffer()
    private var lastTiles: IntArray? = null
    private var lastAppearance: ByteArray? = null
    private var masked = IntArray(0)
    var hits = 0L
        private set
    var fills = 0L
        private set

    fun read(tiles: IntArray, appearance: ByteArray): IntArray {
        if (tiles === lastTiles && appearance === lastAppearance) {
            hits++
            return masked
        }
        masked = scratch.prepare(tiles, appearance)
        lastTiles = tiles
        lastAppearance = appearance
        fills++
        return masked
    }
}
