package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

private const val SURVEYOR_X=90f
private const val SURVEYOR_Y=73f
private const val SURVEYOR_UNIT=80f
private const val BOOT=0xff1d152b.toInt()
private const val LAMP_CORE=0xffffe5a7.toInt()

/** The pre-stride Canvas commands, frozen as a detached Android raster oracle. */
private fun historicalSurveyor(c:Canvas,facingLeft:Boolean) {
    val p=Paint(Paint.ANTI_ALIAS_FLAG)
    val b=RectF()
    val shape=Path()
    c.save();c.translate(SURVEYOR_X,SURVEYOR_Y);c.scale(if(facingLeft) -SURVEYOR_UNIT else SURVEYOR_UNIT,SURVEYOR_UNIT)
    p.color=BOOT
    b.set(-.30f,.59f,-.04f,.72f);c.drawRoundRect(b,.028f,.028f,p)
    b.set(.06f,.59f,.30f,.72f);c.drawRoundRect(b,.028f,.028f,p)
    shape.moveTo(-.15f,-.36f);shape.lineTo(.16f,-.36f);shape.lineTo(.33f,.57f)
    shape.lineTo(-.02f,.50f);shape.lineTo(-.30f,.63f);shape.close()
    p.color=0xff9b719d.toInt();c.drawPath(shape,p)
    p.color=0xffe1bdd2.toInt();c.drawCircle(.02f,-.43f,.245f,p)
    p.color=0xff302541.toInt();b.set(-.01f,-.56f,.29f,-.33f);c.drawRoundRect(b,.075f,.075f,p)
    p.color=0xfff9cd91.toInt();c.drawRect(.10f,-.49f,.24f,-.445f,p)
    p.color=0xffe4bb96.toInt();c.drawLine(-.18f,-.12f,-.43f,.23f,p)
    b.set(-.47f,.15f,-.27f,.42f);c.drawRoundRect(b,.048f,.048f,p)
    p.color=LAMP_CORE;c.drawRect(-.423f,.214f,-.314f,.36f,p)
    c.restore()
}

/** Check detached software Canvas only; not Activity, input, collision, or capture evidence. */
internal fun verifySurveyorStride() {
    val art=FieldArt()
    val historical=Bitmap.createBitmap(180,154,Bitmap.Config.ARGB_8888)
    val actual=Bitmap.createBitmap(180,154,Bitmap.Config.ARGB_8888)
    try {
        val c=Canvas(actual)
        val initial=c.saveCount
        for(facingLeft in listOf(false,true)) {
            historical.eraseColor(Color.TRANSPARENT)
            historicalSurveyor(Canvas(historical),facingLeft)
            fun render(stride:Float,lift:Float) {
                actual.eraseColor(Color.TRANSPARENT)
                art.surveyor(c,SURVEYOR_X,SURVEYOR_Y,SURVEYOR_UNIT,facingLeft,stride,lift)
                check(c.saveCount==initial)
            }
            fun bootAtFloor(localLeft:Boolean):Int {
                val screenLeft=localLeft!=facingLeft
                val cols=if(screenLeft) 64..87 else 92..115
                return (128..131).sumOf { y -> cols.count { x -> actual.getPixel(x,y)==BOOT } }
            }
            fun lampY():Double {
                var yTotal=0
                var samples=0
                for(y in 80..115) for(x in 48..132) if(actual.getPixel(x,y)==LAMP_CORE) {
                    yTotal+=y
                    samples++
                }
                check(samples>=30) { "Missing unchanged lantern core palette" }
                return yTotal.toDouble()/samples
            }
            fun boundsAndTorso() {
                // 0.47×80 maximum width, -0.675×80 head, +0.72×80 foot floor; AA guard.
                val minX=if(facingLeft) 62 else 51
                val maxX=if(facingLeft) 129 else 117
                for(y in 0 until actual.height) for(x in 0 until actual.width) {
                    if(Color.alpha(actual.getPixel(x,y))!=0) check(x in minX..maxX && y in 18..131)
                    if(y in 22..57) check(actual.getPixel(x,y)==historical.getPixel(x,y))
                }
            }
            render(0f,0f)
            check(actual.sameAs(historical)) { "Resting surveyor changed from the historic raster" }
            val idleLamp=lampY()
            check(bootAtFloor(true)>10 && bootAtFloor(false)>10)
            render(1f,0f)
            check(!actual.sameAs(historical) && bootAtFloor(true)==0 && bootAtFloor(false)>10)
            check(lampY()<idleLamp-1.0)
            boundsAndTorso()
            render(-1f,0f)
            check(bootAtFloor(true)>10 && bootAtFloor(false)==0)
            check(lampY()>idleLamp+1.0)
            boundsAndTorso()
            for(swing in listOf(-1f,0f,1f)) {
                render(swing,1f)
                check(bootAtFloor(true)==0 && bootAtFloor(false)==0)
                boundsAndTorso()
            }
            for((swing,tuck) in listOf(Float.NaN to .5f,.5f to Float.POSITIVE_INFINITY,2f to 0f,0f to -.1f)) {
                render(swing,tuck)
                check(actual.sameAs(historical)) { "Invalid phase must use the exact idle raster" }
            }
        }
    } finally {
        actual.recycle()
        historical.recycle()
    }
}
