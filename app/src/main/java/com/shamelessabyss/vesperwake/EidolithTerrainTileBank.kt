// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.os.Looper
import com.shamelessabyss.vesperwake.core.EidolithTerrainBankLayout
import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Snapshot of the canonical Canvas terrain sprites for native use. Build on a
 * worker once per art epoch, with isolated painter state. Descriptor IDs are
 * unchanged. No bitmap, Context, or AssetManager is retained after this returns.
 */
internal class EidolithTerrainTileBank private constructor(
    private val rgba: ByteBuffer,
) {
    /** Fixed row-major, little-endian premultiplied RGBA8888 in sRGB. */
    fun pixels(): ByteBuffer = rgba.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)

    /** Prepare an optional replacement off the UI thread; no live Field uses it yet. */
    fun selectArt(shaleOptIn: Boolean, bake: (ByteBuffer) -> Boolean):
        EidolithTerrainBankLayout.Selection<EidolithTerrainTileBank> {
        if (!shaleOptIn) return EidolithTerrainBankLayout.select(this, null, EidolithTerrainTileBank::pixels)
        check(Looper.myLooper() !== Looper.getMainLooper()) { "Terrain art preparation belongs on a worker" }
        val replacement = EidolithTerrainBankLayout.bakedCopy(pixels(), bake)
        val shale = replacement?.let(::EidolithTerrainTileBank)
        return EidolithTerrainBankLayout.select(this, shale, EidolithTerrainTileBank::pixels)
    }

    companion object {
        const val TILE = EidolithTerrainBankLayout.TILE
        const val COLUMNS = EidolithTerrainBankLayout.COLUMNS
        const val ROWS = EidolithTerrainBankLayout.ROWS
        const val WIDTH = EidolithTerrainBankLayout.WIDTH
        const val HEIGHT = EidolithTerrainBankLayout.HEIGHT
        const val ROW_BYTES = EidolithTerrainBankLayout.ROW_BYTES
        const val BYTE_COUNT = EidolithTerrainBankLayout.BYTE_COUNT

        fun prepare(assets: AssetManager): EidolithTerrainTileBank {
            check(Looper.myLooper() !== Looper.getMainLooper()) { "Terrain tile bank preparation belongs on a worker" }
            check(ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN)
            val packed = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888, true,
                ColorSpace.get(ColorSpace.Named.SRGB)).apply { density = Bitmap.DENSITY_NONE }
            try {
                val canvas = Canvas(packed)
                SpriteAtlas(assets).use { art ->
                    val finish = EidolithTerrainFinish(art)
                    try {
                        for (id in 0 until PrismaAtlas.TERRAIN_COUNT) {
                            val left = (id % COLUMNS * TILE).toFloat()
                            val top = (id / COLUMNS * TILE).toFloat()
                            finish.draw(canvas, id, left, top, left + TILE, top + TILE)
                        }
                    } finally { finish.close() }
                }
                check(packed.rowBytes == ROW_BYTES && packed.byteCount == BYTE_COUNT)
                check(packed.isPremultiplied && packed.colorSpace?.isSrgb == true)
                val bytes = ByteBuffer.allocateDirect(BYTE_COUNT).order(ByteOrder.LITTLE_ENDIAN)
                packed.copyPixelsToBuffer(bytes)
                check(bytes.position() == BYTE_COUNT)
                bytes.rewind()
                return EidolithTerrainTileBank(bytes.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN))
            } finally {
                // This software bitmap was only used in the isolated builder; no
                // HWUI display list or app lifecycle can hold it.
                packed.recycle()
            }
        }
    }
}
