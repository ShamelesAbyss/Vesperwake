package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import com.shamelessabyss.vesperwake.core.RainSurfaceImpact

/** A few original, short-lived surface droplets; caller proves rain, exposure, and motion admission. */
internal class RainSurfaceImpactPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun draw(canvas: Canvas, x: Float, y: Float, tile: Float, clockTicks: Long, worldX: Int, worldY: Int) {
        if (!x.isFinite() || !y.isFinite() || !tile.isFinite() || tile < 8f) return
        val age = RainSurfaceImpact.frame(clockTicks, worldX, worldY, eligible = true)
        if (age < 0) return
        val progress = age / 4f
        val rise = tile * (.075f + .045f * progress)
        val spread = tile * (.10f + .065f * progress)
        val center = x + tile * .5f
        paint.color = (maxOf(36, 138 - age * 24) shl 24) or 0x009ecde3
        paint.strokeWidth = maxOf(1f, tile * .035f)
        canvas.drawLine(center, y + tile * .025f, center, y - rise, paint)
        canvas.drawLine(center, y + tile * .025f, center - spread, y - rise * .72f, paint)
        canvas.drawLine(center, y + tile * .025f, center + spread, y - rise * .72f, paint)
    }
}
