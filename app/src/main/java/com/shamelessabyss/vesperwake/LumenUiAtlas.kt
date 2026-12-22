// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/**
 * ZERO-Canvas procedural glyph atlas descriptor for LUMEN Vulkan text rendering.
 * The RGBA8 pixel buffer is rasterized natively in pure C++17 (`eidolith_lumen_font.hpp`)
 * and uploaded directly to DEVICE_LOCAL GPU memory — zero OS Canvas, Bitmap, or Paint imports.
 */
internal class LumenUiAtlas private constructor(
    val width: Int,
    val height: Int,
    val lineHeightPx: Float,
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

    private val inv = 1f / width.toFloat()

    private fun codepointToIndex(cp: Int): Int = when {
        cp in 32..126 -> cp - 32
        cp == 0x00B7 -> 95  // ·
        cp == 0x2192 -> 96  // →
        cp == 0x2013 -> 97  // –
        cp == 0x2191 -> 98  // ↑
        cp == 0x2295 -> 99  // ⊕
        cp == 0x2026 -> 100 // …
        cp == 0x00D7 -> 101 // ×
        cp == 0x2022 -> 102 // •
        else -> '?'.code - 32
    }

    // Same 95 printable ASCII cells and eight symbols as the native font.
    // Do not allocate a glyph on every HUD character on every vsync.
    private val glyphs = Array(95 + 8) { descriptor(it) }
    fun glyph(ch: Char): Glyph = glyphs[codepointToIndex(ch.code)]

    private fun descriptor(idx: Int): Glyph {
        val col = idx % COLS
        val row = idx / COLS
        val x0 = (col * CELL_W + 1).toFloat()
        val y0 = (row * CELL_H + 1).toFloat()
        val gw = (GLYPH_W * SCALE).toFloat()
        val gh = (GLYPH_H * SCALE).toFloat()
        return Glyph(
            u0 = x0 * inv,
            v0 = y0 * inv,
            u1 = (x0 + gw) * inv,
            v1 = (y0 + gh) * inv,
            w = gw,
            h = gh,
            advance = gw + 2f,
        )
    }

    fun measureWidth(text: String, heightPx: Float): Float {
        if (text.isEmpty() || lineHeightPx <= 0f) return 0f
        val s = heightPx / lineHeightPx
        return text.length * (GLYPH_W * SCALE + 2f) * s
    }

    fun uploadTo(runtime: EidolithNativeRuntime): Boolean =
        runtime.uploadNativeFontAtlas()

    companion object {
        const val ATLAS_SIZE = 256
        private const val GLYPH_W = 5
        private const val GLYPH_H = 7
        private const val SCALE = 2
        private const val CELL_W = GLYPH_W * SCALE + 2
        private const val CELL_H = GLYPH_H * SCALE + 2
        private const val COLS = 16

        fun bake(): LumenUiAtlas = LumenUiAtlas(
            width = ATLAS_SIZE,
            height = ATLAS_SIZE,
            lineHeightPx = (GLYPH_H * SCALE).toFloat(),
        )
    }
}
