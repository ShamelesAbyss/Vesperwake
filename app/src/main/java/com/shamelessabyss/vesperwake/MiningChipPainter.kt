package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.MiningChipEffect
import com.shamelessabyss.vesperwake.core.MiningChipProfile
import com.shamelessabyss.vesperwake.core.Tile

/** Groundspark is display-only. The caller supplies elapsed ticks and the committed cell. */
internal class MiningChipPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chip = Path()

    fun draw(canvas: Canvas, x: Float, y: Float, tilePx: Float, material: Tile,
             age: Float, limit: Int, salt: Int) {
        if (!x.isFinite() || !y.isFinite() || !tilePx.isFinite() || tilePx <= 0f ||
            !age.isFinite() || age < 0f || age >= 16f || limit <= 0) return
        // Guard intermediate coordinates before resetting any graphics state.
        if (!(x - tilePx).isFinite() || !(y - tilePx).isFinite() ||
            !(x + 2f * tilePx).isFinite() || !(y + 2f * tilePx).isFinite()) return
        val profile = MiningChipEffect.profile(material) ?: return
        val color = when (material) {
            Tile.MOSS -> 0xff9eb685.toInt()
            Tile.EARTH -> 0xffc99a79.toInt()
            Tile.STONE -> 0xffaaa4ba.toInt()
            Tile.LUMEN -> 0xffcaaaf4.toInt()
            else -> return
        }
        val time = age / 16f
        val fade = 1f - time
        var state = salt xor 0x54a26df5
        val count = limit.coerceAtMost(profile.particleCount)
        for (index in 0 until count) {
            // Advance every stable particle slot even while a material's cadence delays it.
            state = state * 1664525 + 1013904223
            val seed = state ushr 8
            if (!profile.isActive(index, age)) continue
            val randomX = (seed and 0xffff) / 65535f
            val randomY = (seed ushr 8 and 0xffff) / 65535f
            val cx = x + tilePx * (.5f + profile.offsetX(index, randomX, time))
            val cy = y + tilePx * (.52f + profile.offsetY(index, randomY, time))
            val w = tilePx * profile.width(index, randomX, time)
            val h = w * profile.heightRatio
            fill.color = color
            fill.alpha = ((211 - index * 12) * fade * fade).toInt()
            drawShape(profile.shape, cx, cy, w, h)
            canvas.drawPath(chip, fill)
        }
    }

    private fun drawShape(shape: MiningChipProfile.Shape, cx: Float, cy: Float, w: Float, h: Float) {
        chip.rewind()
        when (shape) {
            MiningChipProfile.Shape.EARTH -> {
                chip.moveTo(cx - w, cy - h * .28f)
                chip.lineTo(cx - w * .22f, cy - h)
                chip.lineTo(cx + w * .78f, cy - h * .62f)
                chip.lineTo(cx + w, cy + h * .18f)
                chip.lineTo(cx + w * .42f, cy + h)
                chip.lineTo(cx - w * .72f, cy + h * .68f)
            }
            MiningChipProfile.Shape.MOSS -> {
                chip.moveTo(cx - w, cy)
                chip.cubicTo(cx - w * .5f, cy - h, cx + w * .42f, cy - h * .9f, cx + w, cy)
                chip.cubicTo(cx + w * .42f, cy + h * .9f, cx - w * .5f, cy + h, cx - w, cy)
            }
            MiningChipProfile.Shape.STONE -> {
                chip.moveTo(cx - w, cy + h * .54f)
                chip.lineTo(cx - w * .38f, cy - h * .78f)
                chip.lineTo(cx + w * .08f, cy - h * .25f)
                chip.lineTo(cx + w, cy - h)
                chip.lineTo(cx + w * .58f, cy + h)
            }
            MiningChipProfile.Shape.LUMEN -> {
                chip.moveTo(cx, cy - h)
                chip.lineTo(cx + w * .27f, cy - h * .28f)
                chip.lineTo(cx + w, cy)
                chip.lineTo(cx + w * .27f, cy + h * .28f)
                chip.lineTo(cx, cy + h)
                chip.lineTo(cx - w * .27f, cy + h * .28f)
                chip.lineTo(cx - w, cy)
                chip.lineTo(cx - w * .27f, cy - h * .28f)
            }
        }
        chip.close()
    }
}
