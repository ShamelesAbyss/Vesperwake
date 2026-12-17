package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Ready = four open corners; blocked = central X. Both are static, shape-readable marks. */
internal class BuildTargetPainter {
    private val open=Path().apply {
        moveTo(.19f,.35f); lineTo(.19f,.19f); lineTo(.35f,.19f)
        moveTo(.65f,.19f); lineTo(.81f,.19f); lineTo(.81f,.35f)
        moveTo(.81f,.65f); lineTo(.81f,.81f); lineTo(.65f,.81f)
        moveTo(.35f,.81f); lineTo(.19f,.81f); lineTo(.19f,.65f)
    }
    private val barred=Path().apply {
        moveTo(.35f,.35f); lineTo(.65f,.65f)
        moveTo(.65f,.35f); lineTo(.35f,.65f)
    }
    private val stroke=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style=Paint.Style.STROKE
        strokeCap=Paint.Cap.ROUND
        strokeJoin=Paint.Join.ROUND
    }

    /** Uses the latest simulation verdict. No inferred readiness or pulsing. */
    fun draw(canvas:Canvas,tileLeft:Float,tileTop:Float,tilePx:Float,ready:Boolean) {
        if(!tileLeft.isFinite() || !tileTop.isFinite() || !tilePx.isFinite() || tilePx !in 8f..256f) return
        val checkpoint=canvas.save()
        try {
            canvas.translate(tileLeft,tileTop)
            canvas.scale(tilePx,tilePx)
            canvas.clipRect(0f,0f,1f,1f)
            val glyph=if(ready) open else barred
            // A one-pixel diagonal AA stroke blends with its dark under-stroke at
            // the blocked X's center. Keep a two-pixel opaque core for that mark;
            // ready corners retain their original width and transparent center.
            val foreground=maxOf(.055f,(if(ready) 1f else 2f)/tilePx)
            stroke.strokeWidth=foreground+maxOf(.068f,1.2f/tilePx)
            stroke.color=0xff160f22.toInt()
            canvas.drawPath(glyph,stroke)
            stroke.strokeWidth=foreground
            stroke.color=if(ready) 0xffd7eed0.toInt() else 0xffffc7cc.toInt()
            canvas.drawPath(glyph,stroke)
        } finally {
            canvas.restoreToCount(checkpoint)
        }
    }
}
