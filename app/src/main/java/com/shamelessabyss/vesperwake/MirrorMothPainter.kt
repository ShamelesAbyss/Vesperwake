package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.MirrorMothPose

/** Original four-lobed silhouette. All paths and paints are retained by the owning View. */
internal class MirrorMothPainter {
    private val wing=Path().apply {
        moveTo(.03f,.02f); cubicTo(.25f,-.48f,.65f,-.69f,1f,-.46f)
        cubicTo(1.04f,-.16f,.8f,.07f,.57f,.1f)
        cubicTo(.7f,.18f,.64f,.43f,.46f,.49f)
        cubicTo(.25f,.46f,.12f,.22f,.03f,.02f); close()
    }
    private val vein=Path().apply {
        moveTo(.08f,.04f); quadTo(.54f,-.12f,.87f,-.42f)
        moveTo(.33f,-.05f); quadTo(.41f,.18f,.52f,.37f)
    }
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin=Paint.Join.ROUND
        strokeCap=Paint.Cap.ROUND
    }

    /** [radius] is the extended half-span in screen pixels; [phase] is a normalized cycle. */
    fun draw(canvas:Canvas,x:Float,y:Float,radius:Float,phase:Float,resting:Boolean) {
        if(!x.isFinite() || !y.isFinite() || !radius.isFinite() || radius<3f) return
        val scale=radius.coerceAtMost(256f)
        val opening=MirrorMothPose.opening(phase)
        val spread=MirrorMothPose.spread(opening,resting)
        val reflection=MirrorMothPose.reflection(opening,resting)
        val rim=MirrorMothPose.reflectiveColor(0xff7e9bb4.toInt(),0xffb9d9eb.toInt(),reflection)
        val eyespot=MirrorMothPose.reflectiveColor(0xffc3a97b.toInt(),0xffffe2a0.toInt(),reflection)
        val checkpoint=canvas.save()
        try {
            canvas.translate(x,y)
            canvas.scale(scale,scale)
            if(resting) canvas.rotate(-18f)
            stampWing(canvas,spread,rim,eyespot)
            stampWing(canvas,-spread,rim,eyespot)
            fill(0xff142036.toInt())
            canvas.drawOval(-.125f,-.4f,.125f,.5f,ink)
            fill(0xffe5f8fe.toInt())
            canvas.drawOval(-.062f,-.35f,.062f,.43f,ink)
            stroke(0xffdaeef8.toInt(),.058f)
            canvas.drawLine(-.026f,-.3f,-.18f,-.6f,ink)
            canvas.drawLine(.026f,-.3f,.18f,-.6f,ink)
            if(resting) {
                stroke(0xfff8d29b.toInt(),.07f)
                canvas.drawLine(-.07f,.43f,-.21f,.58f,ink)
                canvas.drawLine(.07f,.43f,.21f,.58f,ink)
            }
        } finally {
            canvas.restoreToCount(checkpoint)
        }
    }

    private fun stampWing(canvas:Canvas,spread:Float,rim:Int,eyespot:Int) {
        val checkpoint=canvas.save()
        try {
            canvas.scale(spread,1f)
            fill(0xff25374d.toInt()); canvas.drawPath(wing,ink)
            stroke(rim,.10f); canvas.drawPath(wing,ink)
            stroke(0xffa0aee2.toInt(),.045f); canvas.drawPath(vein,ink)
            fill(eyespot); canvas.drawOval(.57f,-.32f,.83f,-.16f,ink)
        } finally {
            canvas.restoreToCount(checkpoint)
        }
    }
    private fun fill(color:Int) { ink.style=Paint.Style.FILL; ink.color=color }
    private fun stroke(color:Int,width:Float) { ink.style=Paint.Style.STROKE; ink.color=color; ink.strokeWidth=width }
}
