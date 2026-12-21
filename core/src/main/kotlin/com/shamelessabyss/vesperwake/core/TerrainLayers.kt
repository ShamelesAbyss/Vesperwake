// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * Immutable after publication. The Field worker owns generation. A display callback may
 * continue using a previous set after the worker has published or skipped many frames.
 * Never publish mutable world or JNI scratch here.
 */
class TerrainLayers private constructor(
    val masked: IntArray,
    val ids: ShortArray,
    val light: ByteArray
) {
    companion object {
        fun prepare(
            raw: IntArray, appearance: ByteArray, geology: ByteArray?,
            left: Int, top: Int, cols: Int, rows: Int, lit: LightField,
            visibility: PrismaVisibilityMask?, strata: StrataSlice?
        ): TerrainLayers {
            require(cols in 1..128 && rows in 1..128)
            val count = cols * rows
            require(raw.size == count && appearance.size == count)
            require(geology == null || geology.size == count * 2)
            require(visibility == null || visibility.size == count)
            val profile = strata?.takeIf { it.first == left && it.columns == cols }
            val lumen = Tile.LUMEN.ordinal
            // Most windows have no concealed ore. They can share the immutable worker
            // raster. A hidden deposit must also disappear from every neighbour mask.
            var masked = raw
            for (i in raw.indices) {
                if (raw[i] == lumen && appearance[i] == OreVisibility.HIDDEN) {
                    if (masked === raw) masked = raw.copyOf()
                    masked[i] = Tile.STONE.ordinal
                }
            }
            // Resolve a lamp's neighbour appearance once. The lamp itself
            // keeps its sprite, but unlit lamps join stone edges around them.
            // This local projection can share masked unless a lamp differs.
            var edges = masked
            for (i in masked.indices) {
                if (masked[i] == lumen &&
                    !PrismaAtlas.isOreVisible(masked, cols, rows, i%cols, i/cols, visibility)) {
                    if (edges === masked) edges = masked.copyOf()
                    edges[i] = Tile.STONE.ordinal
                }
            }
            val ids = ShortArray(count)
            val light = ByteArray(count)
            var i = 0
            for (row in 0 until rows) {
                val y = top + row
                for (col in 0 until cols) {
                    val x = left + col
                    val tile = masked[i]
                    val secondary = geology?.get(count + i)?.toInt() ?: 0
                    val deep = if (y > (profile?.elevation(col) ?: 13)) 128 else 0
                    light[i] = (lit.at(x, y).coerceIn(0,15) or deep or ((secondary and 7) shl 4)).toByte()

                    var id = -1
                    if (tile in 1..5) {
                        // An installed lamp can be enclosed. Keep its own sprite even
                        // when the ordinary ore policy would draw its host instead.
                        val plane = if (tile == lumen && edges[i] != lumen) masked else edges
                        var mask = 0
                        if (row == 0 || PrismaAtlas.connects(tile, plane[i-cols])) mask = mask or PrismaAtlas.NORTH
                        if (col+1 == cols || PrismaAtlas.connects(tile, plane[i+1])) mask = mask or PrismaAtlas.EAST
                        if (row+1 == rows || PrismaAtlas.connects(tile, plane[i+cols])) mask = mask or PrismaAtlas.SOUTH
                        if (col == 0 || PrismaAtlas.connects(tile, plane[i-1])) mask = mask or PrismaAtlas.WEST
                        id = PrismaAtlas.terrainId(tile, mask, PrismaAtlas.variant(x, y, tile))
                    }
                    if (geology != null && tile != lumen) {
                        val bed = (geology[i].toInt() and 255) ushr 3
                        if (bed != 0) {
                            val edge = row > 0 && (geology[i-cols].toInt() and 255) ushr 3 != bed
                            val fill = (secondary ushr 3) and 15
                            val sprite = if (bed == 1 && fill > 0 && tile == Tile.AIR.ordinal)
                                239 + fill else id and 255
                            id = 0x4000 or (if (edge) 0x2000 else 0) or (bed shl 8) or sprite
                        }
                    }
                    ids[i++] = id.toShort()
                }
            }
            return TerrainLayers(masked, ids, light)
        }
    }
}
