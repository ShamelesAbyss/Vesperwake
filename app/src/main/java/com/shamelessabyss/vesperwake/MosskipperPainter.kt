package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.abs

/** An original ground-anchored silhouette. Pose comes from the world snapshot, never painter-owned time. */
internal class MosskipperPainter {
    companion object {
        const val EYE=0xffefffec.toInt()
        const val BROW=0xffc2edd5.toInt()
        const val BODY=0xff609e88.toInt()
        const val SHADOW=0xff213d40.toInt()
    }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val body=Path().apply {
        moveTo(-.35f,-.205f)
        cubicTo(-.34f,-.345f,-.16f,-.410f,.07f,-.345f)
        cubicTo(.06f,-.470f,.115f,-.542f,.221f,-.470f)
        cubicTo(.300f,-.464f,.348f,-.376f,.315f,-.280f)
        cubicTo(.293f,-.150f,.177f,-.082f,.028f,-.109f)
        cubicTo(-.127f,-.078f,-.311f,-.109f,-.35f,-.205f)
        close()
    }
    private val leaf=Path().apply {
        moveTo(-.170f,-.328f)
        quadTo(-.333f,-.433f,-.285f,-.615f)
        quadTo(-.110f,-.545f,-.069f,-.383f)
        quadTo(-.096f,-.382f,-.170f,-.328f)
        close()
    }
    private val vein=Path().apply {
        moveTo(-.266f,-.551f)
        quadTo(-.235f,-.470f,-.145f,-.383f)
    }
    private val leftFoot=Path().apply {
        moveTo(-.207f,-.182f); quadTo(-.243f,-.070f,-.331f,-.035f)
    }
    private val rightFoot=Path().apply {
        moveTo(.138f,-.140f); quadTo(.169f,-.086f,.250f,-.038f)
    }
    private val stripe=Path().apply {
        moveTo(-.275f,-.214f)
        cubicTo(-.204f,-.292f,-.042f,-.317f,.115f,-.264f)
    }

    fun draw(canvas:Canvas,x:Float,floor:Float,tile:Float,left:Boolean,gait:Float=0f) {
        if(!x.isFinite() || !floor.isFinite() || tile !in 4f..256f) return
        val step=if(gait.isFinite()) gait.coerceIn(-1f,1f) else 0f
        val bob=abs(step)
        val checkpoint=canvas.save()
        try {
            canvas.translate(x,floor)
            canvas.scale(if(left) -tile else tile,tile)
            paint.style=Paint.Style.FILL
            paint.color=SHADOW
            canvas.drawOval(-.37f,-.053f,.37f,-.011f,paint)
            val pose=canvas.save()
            try {
                canvas.translate(0f,-.014f*bob)
                paint.color=0xff579d78.toInt()
                canvas.drawPath(leaf,paint)
                paint.strokeCap=Paint.Cap.ROUND
                paint.style=Paint.Style.STROKE
                paint.color=0xff91cba4.toInt()
                paint.strokeWidth=.019f
                canvas.drawPath(vein,paint)
                paint.color=0xff79b999.toInt()
                paint.strokeWidth=.049f
                val leftState=canvas.save()
                try {
                    canvas.rotate(step*8f,-.207f,-.182f)
                    canvas.drawPath(leftFoot,paint)
                } finally { canvas.restoreToCount(leftState) }
                val rightState=canvas.save()
                try {
                    canvas.rotate(-step*8f,.138f,-.140f)
                    canvas.drawPath(rightFoot,paint)
                } finally { canvas.restoreToCount(rightState) }
                paint.style=Paint.Style.FILL
                paint.color=BODY
                canvas.drawPath(body,paint)
                paint.style=Paint.Style.STROKE
                paint.color=BROW
                paint.strokeWidth=.024f
                canvas.drawPath(stripe,paint)
                paint.style=Paint.Style.FILL
                paint.color=SHADOW
                canvas.drawCircle(.224f,-.369f,.064f,paint)
                paint.color=EYE
                canvas.drawCircle(.234f,-.379f,.029f,paint)
            } finally {
                canvas.restoreToCount(pose)
            }
        } finally {
            canvas.restoreToCount(checkpoint)
        }
    }
}
