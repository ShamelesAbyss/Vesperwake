// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import java.nio.ByteBuffer
import kotlin.math.ceil

/**
 * Baked RGBA8 bitmap glyph atlas for LUMEN Vulkan text rendering (descriptor binding 2).
 * Rasterizes glyphs once at startup into an offscreen bitmap, uploads to DEVICE_LOCAL GPU memory,
 * and discards the bitmap immediately so runtime gameplay performs ZERO Canvas text calls.
 */
internal class LumenUiAtlas private constructor(
    val width: Int,
    val height: Int,
    val lineHeightPx: Float,
    private val glyphs: Map<Char, Glyph>,
    private val fallback: Glyph,
    private val rgbaBytes: ByteArray,
) {
    data class Glyph(
        val u0: Float,
        val v0: Float,
        val u1: Float,
        val v1: Float,
        val w: Float,
        val h: Float,
        val advance: Float,
    )

    fun glyph(ch: Char): Glyph = glyphs[ch] ?: fallback

    fun measureWidth(text: String, heightPx: Float): Float {
        if (text.isEmpty() || lineHeightPx <= 0f) return 0f
        val s = heightPx / lineHeightPx
        var total = 0f
        for (i in text.indices) total += glyph(text[i]).advance * s
        return total
    }

    fun uploadTo(runtime: EidolithNativeRuntime): Boolean =
        runtime.uploadUiAtlas(width, height, rgbaBytes)

    companion object {
        const val ATLAS_SIZE = 512
        private const val EXTRA_CHARS = "·→–↑⊕…×•"
        private const val BASE_FONT_PX = 28f
        private const val PAD = 2

        fun bake(assets:android.content.res.AssetManager): LumenUiAtlas {
            val chars = buildList {
                for (c in 32..126) add(c.toChar())
                for (c in EXTRA_CHARS) if (c !in this) add(c)
            }
            val bmp = Bitmap.createBitmap(ATLAS_SIZE, ATLAS_SIZE, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xffffffff.toInt()
                textSize = BASE_FONT_PX
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val fm = paint.fontMetrics
            val ascent = -fm.ascent
            val lineH = ceil(fm.descent - fm.ascent) + 2f
            val cellH = ceil(lineH).toInt() + PAD * 2

            val map = HashMap<Char, Glyph>(chars.size)
            var cx = PAD
            var cy = PAD
            val inv = 1f / ATLAS_SIZE.toFloat()

            for (ch in chars) {
                val s = ch.toString()
                val adv = paint.measureText(s).coerceAtLeast(1f)
                val gw = ceil(adv).toInt() + 2
                if (cx + gw + PAD > ATLAS_SIZE) {
                    cx = PAD
                    cy += cellH
                }
                if (cy + cellH > ATLAS_SIZE) break
                canvas.drawText(s, cx.toFloat(), cy.toFloat() + ascent, paint)
                val g = Glyph(
                    u0 = cx.toFloat() * inv,
                    v0 = cy.toFloat() * inv * .5f,
                    u1 = (cx + gw).toFloat() * inv,
                    v1 = (cy + ceil(lineH)).toFloat() * inv * .5f,
                    w = gw.toFloat(),
                    h = lineH,
                    advance = adv,
                )
                map[ch] = g
                cx += gw + PAD
            }

            val pageBytes = ATLAS_SIZE * ATLAS_SIZE * 4
            val bytes = ByteArray(pageBytes * 2)
            bmp.copyPixelsToBuffer(ByteBuffer.wrap(bytes))
            bmp.recycle()
            // One immutable second page at binding 2. Straight RGBA, no bitmap conversion.
            assets.open("prisma/lanternfen.rgba.gz").use { compressed ->
                java.io.DataInputStream(java.util.zip.GZIPInputStream(compressed)).use {
                    it.readFully(bytes,pageBytes,pageBytes)
                    check(it.read()==-1)
                }
            }

            val fallback = map['?'] ?: Glyph(0f, 0f, 0f, 0f, BASE_FONT_PX * 0.5f, lineH, BASE_FONT_PX * 0.5f)
            return LumenUiAtlas(ATLAS_SIZE, ATLAS_SIZE * 2, lineH, map, fallback, bytes)
        }
    }
}
