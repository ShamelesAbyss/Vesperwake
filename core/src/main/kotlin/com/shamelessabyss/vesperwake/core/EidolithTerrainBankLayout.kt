// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Exact physical layout of one finished, premultiplied sRGB RGBA terrain bank. */
object EidolithTerrainBankLayout {
    const val TILE = PrismaAtlas.TILE_PIXELS
    const val COLUMNS = PrismaAtlas.TERRAIN_COLUMNS
    const val ROWS = (PrismaAtlas.TERRAIN_COUNT + COLUMNS - 1) / COLUMNS
    const val WIDTH = COLUMNS * TILE
    const val HEIGHT = ROWS * TILE
    const val ROW_BYTES = WIDTH * 4
    const val BYTE_COUNT = ROW_BYTES * HEIGHT
    const val FIRST_SHALE_ID = 96
    const val LAST_SHALE_ID = 143

    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int)
    enum class Art(val epoch: Long) { STOCK(1), SHALE_V1(2) }
    class Selection<T> internal constructor(val art: Art, val bank: T)

    fun bounds(id: Int): Bounds {
        require(id in 0 until PrismaAtlas.TERRAIN_COUNT)
        val x = id % COLUMNS * TILE
        val y = id / COLUMNS * TILE
        return Bounds(x, y, x + TILE, y + TILE)
    }

    /** Both consumers must use the same selected owner for a Field. */
    fun <T : Any> select(stock: T, shale: T?, pixels: (T) -> ByteBuffer): Selection<T> =
        if (shale != null && isShaleReplacement(pixels(stock), pixels(shale))) Selection(Art.SHALE_V1, shale)
        else Selection(Art.STOCK, stock)

    /** The synchronous baker sees scratch only; no writable alias to the result escapes. */
    fun bakedCopy(stock: ByteBuffer, bake: (ByteBuffer) -> Boolean): ByteBuffer? {
        if (!prepared(stock)) return null
        val scratch = ByteBuffer.allocateDirect(BYTE_COUNT).order(ByteOrder.LITTLE_ENDIAN)
        scratch.put(stock.duplicate()).rewind()
        val ok = try {
            bake(scratch.duplicate().order(ByteOrder.LITTLE_ENDIAN))
        } catch (_: RuntimeException) {
            false
        } catch (_: LinkageError) {
            false
        }
        if (!ok) return null
        val frozen = ByteBuffer.allocateDirect(BYTE_COUNT).order(ByteOrder.LITTLE_ENDIAN)
        frozen.put(scratch).rewind()
        return frozen.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun prepared(b: ByteBuffer): Boolean =
        b.isDirect && b.isReadOnly && b.order() == ByteOrder.LITTLE_ENDIAN &&
            b.position() == 0 && b.limit() == BYTE_COUNT && b.capacity() == BYTE_COUNT

    private fun isShaleReplacement(stock: ByteBuffer, shale: ByteBuffer): Boolean {
        if (!prepared(stock) || !prepared(shale) || stock === shale) return false
        var changed = false
        for (id in 0 until PrismaAtlas.TERRAIN_COUNT) {
            val tile = bounds(id)
            val editable = id in FIRST_SHALE_ID..LAST_SHALE_ID
            for (y in tile.top until tile.bottom) for (x in tile.left until tile.right) {
                val p = y * ROW_BYTES + x * 4
                if (editable && (shale[p + 3].toInt() and 255) != 255) return false
                for (ch in 0..3) {
                    if (stock[p + ch] == shale[p + ch]) continue
                    if (!editable) return false
                    changed = true
                }
            }
        }
        return changed
    }
}
