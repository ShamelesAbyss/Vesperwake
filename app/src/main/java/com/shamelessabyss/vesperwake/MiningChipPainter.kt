package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
        for (index in 0 until limit.coerceAtMost(6)) {
            // Schedule positions, not visibility, from the deterministic cell salt.
            state = state * 1664525 + 1013904223
            val seed = state ushr 8
            val offsetX = ((seed and 31) - 15f) / 100f
            val offsetY = ((seed ushr 5 and 31) - 15f) / 125f
            val direction = if (index and 1 == 0) -1f else 1f
            val speed = .24f + (seed ushr 10 and 15) / 40f
            val lift = .82f + (seed ushr 14 and 15) / 37.5f
            val rx = (.102f - (seed ushr 18 and 7) * .005f) * (1f - time * .37f)
            val ry = rx * .72f
            val cx = x + tilePx * (.5f + offsetX + direction * time * speed)
            val cy = y + tilePx * (.52f + offsetY - time * (lift - .96f * time))
            fill.color = color
            fill.alpha = ((211 - index * 12) * fade * fade).toInt()
            val w = tilePx * rx
            val h = tilePx * ry
            // Irregular, compact splinter: no ray, bloom, shadow or light contribution.
            chip.rewind()
            chip.moveTo(cx - w, cy + h * .45f)
            chip.lineTo(cx - w * .28f, cy - h)
            chip.lineTo(cx + w, cy - h * .24f)
            chip.lineTo(cx + w * .48f, cy + h)
            chip.close()
            canvas.drawPath(chip, fill)
        }
    }
}
