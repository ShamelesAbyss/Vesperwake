package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Two persistent Paths per authored wind-scoured grass shape. No scattering or simulation. */
internal class SteppeSplinterPainter {
    private val facets=Array(4){i ->
        val lean=if(i and 1==0) 1f else -1f
        val top=if(i and 2==0) -.46f else -.35f
        Path().apply {
            moveTo(-.31f*lean,0f); lineTo(.31f*lean,0f); lineTo(.29f*lean,-.13f); lineTo(.11f*lean,-.13f)
            lineTo(.21f*lean,top); lineTo(-.055f*lean,-.19f); lineTo(-.17f*lean,-.28f)
            lineTo(-.18f*lean,-.08f); close()
            // Wind-polished apron, flattened against this same exposed ground cell.
            // Reuses matte fill: no new shine, hit target, path draw, or ore semantics.
            moveTo(-.49f*lean,-.008f)
            lineTo(-.245f*lean,-.008f)
            lineTo(-.303f*lean,-.093f)
            lineTo(-.366f*lean,-.115f)
            close()
        }
    }
    private val veins=Array(4){i ->
        val lean=if(i and 1==0) 1f else -1f
        val top=if(i and 2==0) -.46f else -.35f
        Path().apply {
            moveTo(-.034f*lean,0f); lineTo(.21f*lean,top)
            moveTo(.085f*lean,-.045f); lineTo(.29f*lean,-.13f)
        }
    }
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    fun draw(canvas:Canvas,variant:Int,x:Float,y:Float,tile:Float,swayDegrees:Float=0f) {
        if(variant !in 0..3 || !x.isFinite() || !y.isFinite() || !tile.isFinite() || tile !in 14f..256f) return
        val sway=if(swayDegrees.isFinite()) swayDegrees.coerceIn(-4.25f,4.25f) else 0f
        val mark=canvas.save()
        try {
            canvas.translate(x+tile*.5f,y)
            canvas.scale(tile,tile)
            if(sway!=0f) canvas.rotate(sway)
            ink.style=Paint.Style.FILL
            ink.color=0xff3c6770.toInt()
            canvas.drawPath(facets[variant],ink)
            ink.style=Paint.Style.STROKE
            ink.strokeWidth=.045f
            ink.color=0xff709f9f.toInt()
            canvas.drawPath(veins[variant],ink)
        } finally {canvas.restoreToCount(mark)}
    }
}
