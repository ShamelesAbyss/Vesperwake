package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.MosskipperPose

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
    private val swingFoot=Path()
    private val stripe=Path().apply {
        moveTo(-.275f,-.214f)
        cubicTo(-.204f,-.292f,-.042f,-.317f,.115f,-.264f)
    }

    fun draw(canvas:Canvas,x:Float,floor:Float,tile:Float,left:Boolean,gait:Float=0f,ambientLeafDegrees:Float=0f) {
        if(!x.isFinite() || !floor.isFinite() || tile !in 4f..256f) return
        val step=MosskipperPose.phase(gait)
        val bob=MosskipperPose.bob(step)
        val checkpoint=canvas.save()
        try {
            canvas.translate(x,floor)
            canvas.scale(if(left) -tile else tile,tile)
            paint.style=Paint.Style.FILL
            paint.color=SHADOW
            canvas.drawOval(-.37f,-.053f,.37f,-.011f,paint)
            val canopy=canvas.save()
            try {
                if (bob != 0f) {
                    canvas.translate(0f,-bob)
                    canvas.rotate(MosskipperPose.leafDegrees(step),-.137f,-.362f)
                } else if (ambientLeafDegrees.isFinite() && ambientLeafDegrees != 0f) {
                    canvas.rotate(ambientLeafDegrees.coerceIn(-4f,4f),-.137f,-.362f)
                }
                paint.color=0xff579d78.toInt()
                canvas.drawPath(leaf,paint)
                paint.strokeCap=Paint.Cap.ROUND
                paint.style=Paint.Style.STROKE
                paint.color=0xff91cba4.toInt()
                paint.strokeWidth=.019f
                canvas.drawPath(vein,paint)
            } finally {
                canvas.restoreToCount(canopy)
            }
            paint.color=0xff79b999.toInt()
            paint.strokeWidth=.049f
            drawFoot(canvas,leftFoot,step,-.207f,-.182f,-.243f,-.070f,-.331f,-.035f,bob)
            drawFoot(canvas,rightFoot,-step,.138f,-.140f,.169f,-.086f,.250f,-.038f,bob)
            if (bob != 0f) canvas.translate(0f,-bob)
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
            canvas.restoreToCount(checkpoint)
        }
    }

    private fun drawFoot(canvas:Canvas,rest:Path,phase:Float,hipX:Float,hipY:Float,
                         bendX:Float,bendY:Float,toeX:Float,toeY:Float,bob:Float) {
        if (bob == 0f) {
            canvas.drawPath(rest,paint)
            return
        }
        val swing=MosskipperPose.swing(phase)
        val reach=MosskipperPose.reach(swing)
        val lift=MosskipperPose.lift(swing)
        swingFoot.rewind()
        swingFoot.moveTo(hipX,hipY-bob)
        swingFoot.quadTo(bendX+reach*.4f,bendY-lift*.55f-bob*.5f,toeX+reach,toeY-lift)
        canvas.drawPath(swingFoot,paint)
    }
}
