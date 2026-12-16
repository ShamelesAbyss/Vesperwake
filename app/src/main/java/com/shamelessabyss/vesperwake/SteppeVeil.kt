package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/**
 * A stationary, thin cirrus formation of the Vitrial Steppe.
 * Call after stars and before ridges, and only for the Steppe.
 * All three asymmetrical ribbons intentionally leave the moon's side of the sky open.
 */
internal class SteppeVeil {
    private val shadow=Path()
    private val silver=Path()
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastWidth=0f
    private var lastHeight=0f

    fun draw(canvas:Canvas,width:Float,height:Float,daylight:Float) {
        if(!width.isFinite() || !height.isFinite() || width<192f || height<180f) return
        if(width!=lastWidth || height!=lastHeight) {
            lastWidth=width; lastHeight=height
            shadow.rewind(); silver.rewind()
            plume(width,height,.075f,.253f,.441f,.026f,.105f)
            plume(width,height,.191f,.271f,.574f,.018f,.140f)
            plume(width,height,.073f,.302f,.299f,.012f,.170f)
        }
        // Slightly more pearlescent in daylight, stationary and low contrast at night.
        val sun=if(daylight.isFinite()) daylight.coerceIn(0f,1f) else 0f
        ink.color=0xff788dae.toInt(); ink.alpha=(34+19*sun).toInt()
        canvas.drawPath(shadow,ink)
        ink.color=0xffbee3ee.toInt(); ink.alpha=(29+19*sun).toInt()
        canvas.drawPath(silver,ink)
    }

    private fun plume(w:Float,h:Float,x0:Float,y:Float,x1:Float,d:Float,shear:Float) {
        val x=x0*w; val xEnd=x1*w; val a=x+(xEnd-x)*.28f
        val b=x+(xEnd-x)*.73f; val bend=(xEnd-x)*shear
        val cy=y*h; val depth=d*h
        shadow.moveTo(x,cy)
        shadow.cubicTo(a,cy-depth*.89f,b,cy+depth*.29f,xEnd,cy-depth)
        shadow.cubicTo(b+bend,cy+depth*.89f,a,cy+depth*.62f,x,cy)
        shadow.close()
        silver.moveTo(x,cy)
        silver.cubicTo(a,cy-depth*.89f,b,cy+depth*.29f,xEnd,cy-depth)
        silver.cubicTo(b,cy+depth*.36f,a,cy-depth*.40f,x,cy)
        silver.close()
    }
}
