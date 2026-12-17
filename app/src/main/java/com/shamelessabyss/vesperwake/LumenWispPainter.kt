package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Field mark only: the simulation owns collision, lifetime, and light. */
internal class LumenWispPainter {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.FILL }
    private val needle=Path().apply {
        moveTo(0f,-.25f); quadTo(.19f,-.05f,0f,.17f)
        quadTo(-.19f,-.05f,0f,-.25f); close()
    }
    private val cradle=Path().apply {
        moveTo(-.30f,.045f); quadTo(-.20f,.24f,0f,.27f)
        quadTo(.20f,.24f,.30f,.045f); lineTo(.21f,.08f)
        quadTo(.13f,.18f,0f,.19f); quadTo(-.13f,.18f,-.21f,.08f); close()
    }

    fun draw(canvas:Canvas,cx:Float,cy:Float,tilePx:Float,settled:Boolean):Boolean {
        if(!cx.isFinite() || !cy.isFinite() || !tilePx.isFinite() || tilePx !in 8f..256f) return false
        val save=canvas.save()
        try {
            canvas.translate(cx,cy); canvas.scale(tilePx,tilePx)
            ink.color=0xfff0ecff.toInt(); ink.alpha=232
            if(settled && tilePx>=14f) {
                canvas.drawCircle(0f,-.055f,.087f,ink)
                ink.color=0xffbfa4d7.toInt(); ink.alpha=208
                canvas.drawPath(cradle,ink)
            } else if(settled) {
                canvas.drawCircle(0f,0f,.135f,ink)
            } else {
                canvas.drawPath(needle,ink)
            }
        } finally {
            canvas.restoreToCount(save)
        }
        return true
    }
}
