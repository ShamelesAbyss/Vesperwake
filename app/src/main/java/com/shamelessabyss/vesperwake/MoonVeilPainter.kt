package com.shamelessabyss.vesperwake
import com.shamelessabyss.vesperwake.core.MoonVeilGeometry

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.shamelessabyss.vesperwake.core.BiomeSkyline

/** A static, translucent fold of high-atmosphere light. Screen decoration only. */
internal class MoonVeilPainter {
    private val folds = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var width = 0
    private var height = 0
    private var skyline: BiomeSkyline? = null

    fun draw(canvas: Canvas, w: Int, h: Int, biome: BiomeSkyline, daylight: Float) {
        val alpha = MoonVeilGeometry.opacity(daylight)
        if (alpha == 0 || w <= 0 || h <= 0) return
        if (w != width || h != height || biome != skyline) {
            val fen = biome == BiomeSkyline.LANTERNFEN
            folds.rewind()
            // Three staggered hems share one path and one shader; their empty gaps
            // let the existing stars and cloud deck show through.
            for (band in 0 until MoonVeilGeometry.BANDS) {
                for (i in 0..MoonVeilGeometry.STEPS) {
                    val t = i.toFloat() / MoonVeilGeometry.STEPS
                    val x = w * MoonVeilGeometry.x(band, t)
                    val y = h * MoonVeilGeometry.y(fen, band, t, false)
                    if (i == 0) folds.moveTo(x, y) else folds.lineTo(x, y)
                }
                for (i in MoonVeilGeometry.STEPS downTo 0) {
                    val t = i.toFloat() / MoonVeilGeometry.STEPS
                    folds.lineTo(w * MoonVeilGeometry.x(band, t), h * MoonVeilGeometry.y(fen, band, t, true))
                }
                folds.close()
            }
            paint.shader = LinearGradient(
                w * .04f, 0f, w * .63f, 0f,
                if (fen) intArrayOf(0x00A173C9, 0xFFA173C9.toInt(), 0xA9C499E7.toInt(), 0x00C499E7)
                else intArrayOf(0x006996B8, 0xFF6996B8.toInt(), 0xA98ABBAF.toInt(), 0x008ABBAF),
                floatArrayOf(0f, .30f, .66f, 1f), Shader.TileMode.CLAMP,
            )
            width = w
            height = h
            skyline = biome
        }
        paint.alpha = alpha
        canvas.drawPath(folds, paint)
    }
}
