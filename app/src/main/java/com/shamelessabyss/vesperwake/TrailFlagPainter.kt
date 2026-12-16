package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Static post and flag; the reachable route differs by silhouette as well as color. */
internal class TrailFlagPainter {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin=Paint.Join.ROUND }
    private val shape=Path()

    fun draw(canvas:Canvas,x:Float,y:Float,tile:Float,reachable:Boolean):Boolean {
        if(!x.isFinite() || !y.isFinite() || !tile.isFinite() || tile<=0f) return false
        val top=y-tile*.68f
        val bottom=y-tile*.47f
        val tip=x+tile*.38f
        val ink=if(reachable) 0xffffd787.toInt() else 0xffb2eafb.toInt()
        val backing=0xff161124.toInt()
        val pole=(tile*.026f).coerceAtLeast(.5f)
        val outline=(tile*.035f).coerceIn(.65f,1.25f)
        paint.style=Paint.Style.FILL
        paint.color=backing
        canvas.drawRect(x-pole-outline,top,x+pole+outline,y,paint)
        paint.color=ink
        canvas.drawRect(x-pole,top,x+pole,y,paint)
        shape.rewind(); shape.moveTo(x,top)
        if(reachable) {
            shape.lineTo(tip,top)
            shape.lineTo(x+tile*.28f,y-tile*.58f)
            shape.lineTo(tip,bottom)
        } else shape.lineTo(tip,y-tile*.58f)
        shape.lineTo(x,bottom); shape.close()
        // At the smallest sizes the dark post alone preserves contrast without filling the notch.
        if(tile>=10f) {
            paint.color=backing
            paint.style=Paint.Style.STROKE; paint.strokeWidth=2f*outline
            canvas.drawPath(shape,paint)
            paint.style=Paint.Style.FILL
        }
        paint.color=ink
        canvas.drawPath(shape,paint)
        return true
    }
}
