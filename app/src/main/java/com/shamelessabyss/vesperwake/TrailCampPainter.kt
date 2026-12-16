package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Camps have an unlit shelter fitting. Installed Lumen is drawn separately from its own tile. */
internal class TrailCampPainter {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val roof=Path()

    fun draw(canvas:Canvas,x:Float,y:Float,tile:Float):Boolean {
        if(!x.isFinite() || !y.isFinite() || !tile.isFinite() || tile !in 1f..256f) return false
        paint.color=0xffb87776.toInt()
        roof.rewind()
        roof.moveTo(x-tile*.10f,y+tile*.20f)
        roof.lineTo(x+tile,y-tile*.72f)
        roof.lineTo(x+tile*2.10f,y+tile*.20f)
        roof.close()
        canvas.drawPath(roof,paint)

        paint.color=0xff251f31.toInt()
        canvas.drawRect(x+tile*.80f,y+tile*.27f,x+tile*1.20f,y+tile*.55f,paint)
        if(tile>=18f) {
            paint.color=0xffcdbfd6.toInt()
            canvas.drawRect(x+tile*.91f,y+tile*.34f,x+tile*1.09f,y+tile*.42f,paint)
        }
        return true
    }
}
