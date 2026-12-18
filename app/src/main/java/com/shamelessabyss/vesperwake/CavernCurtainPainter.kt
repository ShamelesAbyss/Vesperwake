// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.Biome
import com.shamelessabyss.vesperwake.core.CavernCurtain
import com.shamelessabyss.vesperwake.core.StrataSlice
import com.shamelessabyss.vesperwake.core.Tile

/** Static two-tone calcite underneath the actual world tiles, light and fog. */
internal class CavernCurtainPainter {
    private val body = Path()
    private val lip = Path()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastCells: IntArray? = null
    private var lastSlice: StrataSlice? = null
    private var lastTop = 0
    private val air = Tile.AIR.ordinal

    fun draw(canvas: Canvas, cells: IntArray, strata: StrataSlice, top: Int, ox: Float, oy: Float, unit: Float, biome: Biome) {
        val n = strata.columns
        if (!unit.isFinite() || unit < CavernCurtain.MIN_TILE_PIXELS || n <= 0 || cells.size % n != 0) return
        if (lastCells !== cells || lastSlice !== strata || lastTop != top) {
            lastCells = cells
            lastSlice = strata
            lastTop = top
            body.rewind()
            lip.rewind()
            for (row in 1 until cells.size / n) for (col in 0 until n) {
                val i = row * n + col
                val style = CavernCurtain.style(strata.first + col, top + row, strata.elevation(col), cells[i] == air, cells[i - n] != air)
                if (style == 0) continue
                val x = col + CavernCurtain.center(style)
                val y = row.toFloat()
                val span = CavernCurtain.halfWidth(style)
                val heel = CavernCurtain.bias(style)
                val end = CavernCurtain.length(style)
                body.moveTo(x - span, y)
                body.lineTo(x + span, y)
                body.cubicTo(x + span * .58f, y + end * .26f, x + heel * .75f, y + end * .82f, x + heel, y + end)
                body.cubicTo(x - span * .29f, y + end * .81f, x - span * .73f, y + end * .2f, x - span, y)
                body.close()
                lip.moveTo(x - span * .85f, y)
                lip.cubicTo(x - span * .61f, y + end * .23f, x - span * .31f, y + end * .61f, x + heel - .01f, y + end * .9f)
                lip.quadTo(x - span * .32f, y + end * .19f, x - span * .42f, y)
                lip.close()
                if (CavernCurtain.pearl(style)) {
                    val split = x + span * .86f
                    body.moveTo(split - .046f, y)
                    body.lineTo(split + .046f, y)
                    body.quadTo(split + .032f, y + end * .24f, split + .013f, y + end * .48f)
                    body.close()
                }
            }
        }
        if (body.isEmpty) return
        val saved = canvas.save()
        try {
            canvas.translate(ox, oy)
            canvas.scale(unit, unit)
            val fen = biome == Biome.LANTERNFEN
            ink.color = if (fen) 0xff302338.toInt() else 0xff1e3440.toInt()
            canvas.drawPath(body, ink)
            ink.color = if (fen) 0x80564763.toInt() else 0x80416870.toInt()
            canvas.drawPath(lip, ink)
        } finally {
            canvas.restoreToCount(saved)
        }
    }
}
