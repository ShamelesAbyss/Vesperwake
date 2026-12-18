// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Compares the transport texture against the existing terrain painter at original resolution. */
internal fun verifyEidolithTerrainTileBank(assets: AssetManager) {
    val first = EidolithTerrainTileBank.prepare(assets).pixels()
    val other = EidolithTerrainTileBank.prepare(assets).pixels()
    check(first.isDirect && first.isReadOnly && first.order() == ByteOrder.LITTLE_ENDIAN)
    check(first.remaining() == EidolithTerrainTileBank.BYTE_COUNT && first == other)
    val tile = EidolithTerrainTileBank.TILE
    val ref = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888).apply { density = Bitmap.DENSITY_NONE }
    try {
        val canvas = Canvas(ref)
        val scratch = ByteBuffer.allocate(ref.byteCount)
        SpriteAtlas(assets).use { art ->
            val finish = EidolithTerrainFinish(art)
            try {
                for (id in 0 until PrismaAtlas.TERRAIN_COUNT) {
                    ref.eraseColor(Color.TRANSPARENT)
                    finish.draw(canvas, id, 0f, 0f, tile.toFloat(), tile.toFloat())
                    scratch.clear()
                    ref.copyPixelsToBuffer(scratch)
                    val x = id % EidolithTerrainTileBank.COLUMNS * tile
                    val y = id / EidolithTerrainTileBank.COLUMNS * tile
                    for (row in 0 until tile) {
                        val bankAt = (y + row) * EidolithTerrainTileBank.ROW_BYTES + 4 * x
                        val refAt = row * ref.rowBytes
                        for (byte in 0 until tile * 4) {
                            check(first[bankAt + byte] == scratch[refAt + byte]) {
                                "Canonical terrain sprite ${id}, row ${row}, byte ${byte} changed"
                            }
                        }
                    }
                }
            } finally { finish.close() }
        }
        // An asymmetric color catches swapped channels and unwanted alpha unpremultiplication.
        ref.eraseColor(Color.argb(128, 240, 64, 16))
        scratch.clear()
        ref.copyPixelsToBuffer(scratch)
        check((scratch[0].toInt() and 255) in 119..121 &&
            (scratch[1].toInt() and 255) in 31..33 &&
            (scratch[2].toInt() and 255) in 7..9 &&
            (scratch[3].toInt() and 255) == 128)
    } finally { ref.recycle() }
}

/** A ready-provider can never replace a non-hardware target or alter its pixels. */
internal fun verifyEidolithSoftwareTerrainFallback(assets: AssetManager) {
    val terrain = IntArray(7 * 6) { id ->
        when { id % 7 == 0 -> 0; id % 6 == 0 -> 4; id % 3 == 0 -> 2; else -> 3 }
    }
    val visibility = com.shamelessabyss.vesperwake.core.PrismaVisibilityMask(
        BooleanArray(terrain.size) { it % 5 == 0 }
    )
    fun draw(source: EidolithReadyTerrainChunks?): IntArray {
        val target = Bitmap.createBitmap(144, 128, Bitmap.Config.ARGB_8888)
        try {
            SpriteAtlas(assets).use { atlas ->
                TerrainSpritePainter(atlas, maxBitmapBuildsPerFrame = 1, gpuChunks = source).use { painter ->
                    repeat(2) { index ->
                        target.eraseColor(Color.TRANSPARENT)
                        painter.draw(Canvas(target), terrain, 7, 6, -3, -2,
                            3.25f + index, 2.5f, 15.24f, 7, visibility)
                        check(painter.gpuChunkDraws == 0 && (painter.bitmapDraws > 0 || painter.directTileDraws > 0))
                    }
                }
            }
            return IntArray(target.width * target.height).also {
                target.getPixels(it, 0, target.width, 0, 0, target.width, target.height)
            }.also { check(it.any { rgba -> rgba != Color.TRANSPARENT }) }
        } finally { target.recycle() }
    }
    val expected = draw(null)
    val actual = draw(EidolithReadyTerrainChunks { _, _, _ -> error("Software Canvas queried a GPU provider") })
    check(actual.contentEquals(expected))
}
