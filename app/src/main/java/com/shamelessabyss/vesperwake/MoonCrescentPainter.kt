package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.roundToInt

/** The unpainted portion of the crescent reveals the actual biome sky. */
internal class MoonCrescentPainter {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xfff0dcf3.toInt() }
    private val crescent=Path().apply {
        addCircle(0f,0f,1.72f,Path.Direction.CW)
        val cut=Path().apply { addCircle(.60f,-.35f,1.60f,Path.Direction.CW) }
        if(!op(cut,Path.Op.DIFFERENCE)) reset()
    }

    fun draw(canvas:Canvas,cx:Float,cy:Float,tile:Float,daylight:Double) {
        if(!cx.isFinite() || !cy.isFinite() || !tile.isFinite() || tile<=0f || !daylight.isFinite()) return
        val alpha=(255.0*((.82-daylight)/.58).coerceIn(0.0,1.0)).roundToInt()
        if(alpha==0 || crescent.isEmpty) return
        ink.alpha=alpha
        val checkpoint=canvas.save()
        try {
            canvas.translate(cx,cy)
            canvas.scale(tile,tile)
            canvas.drawPath(crescent,ink)
        } finally {
            canvas.restoreToCount(checkpoint)
        }
    }
}
