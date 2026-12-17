package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Smooth, static twilight contrast. This is ink on an existing roof, not scene lighting. */
internal fun campRidgeAlpha(tile:Float,daylight:Float,detailAllowed:Boolean):Int {
    if(!detailAllowed || !tile.isFinite() || tile !in 24f..256f || !daylight.isFinite()) return 0
    val t=((.60f-daylight)/(.60f-.15f)).coerceIn(0f,1f)
    return (255f*t*t*(3f-2f*t)+.5f).toInt()
}

/** Camps have an unlit shelter fitting. Installed Lumen is drawn separately from its own tile. */
internal class TrailCampPainter {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val roof=Path()
    private val ridge=Path()

    fun draw(canvas:Canvas,x:Float,y:Float,tile:Float,daylight:Float=1f,detailAllowed:Boolean=true):Boolean {
        if(!x.isFinite() || !y.isFinite() || !tile.isFinite() || tile !in 1f..256f) return false
        paint.color=0xffb87776.toInt()
        roof.rewind()
        roof.moveTo(x-tile*.10f,y+tile*.20f)
        roof.lineTo(x+tile,y-tile*.72f)
        roof.lineTo(x+tile*2.10f,y+tile*.20f)
        roof.close()
        canvas.drawPath(roof,paint)
        val alpha=campRidgeAlpha(tile,daylight,detailAllowed)
        if(alpha>0) {
            ridge.rewind()
            ridge.moveTo(x+tile*.63f,y-tile*.32f)
            ridge.lineTo(x+tile,y-tile*.62f)
            ridge.lineTo(x+tile*1.37f,y-tile*.32f)
            paint.color=(alpha shl 24) or 0x00b8b2cb
            paint.style=Paint.Style.STROKE
            paint.strokeWidth=tile*.065f
            canvas.drawPath(ridge,paint)
            paint.style=Paint.Style.FILL
        }

        paint.color=0xff251f31.toInt()
        canvas.drawRect(x+tile*.80f,y+tile*.27f,x+tile*1.20f,y+tile*.55f,paint)
        if(tile>=18f) {
            paint.color=0xffcdbfd6.toInt()
            canvas.drawRect(x+tile*.91f,y+tile*.34f,x+tile*1.09f,y+tile*.42f,paint)
        }
        return true
    }
}
