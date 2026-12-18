package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.GlassbackLimbPose

/** Resting shell and warning crest share the authoritative floor. This never advances an encounter. */
internal class GlassbackPainter {
    companion object {
        const val GUARD_PLATE=0xff8f7bc5.toInt()
        const val WARN_PLATE=0xffd98c76.toInt()
        const val WARN_RIDGE=0xffffb689.toInt()
        const val EYE=0xffffe8c7.toInt()
    }

    private val limbPose=GlassbackLimbPose()
    private val limbSegments=FloatArray(32)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val shell=Path().apply {
        moveTo(-.385f,-.060f); lineTo(-.355f,-.254f); lineTo(-.198f,-.422f)
        lineTo(.110f,-.439f); lineTo(.281f,-.340f); lineTo(.362f,-.241f)
        lineTo(.394f,-.144f); lineTo(.346f,-.064f); lineTo(.152f,-.037f)
        lineTo(-.258f,-.040f); close()
    }
    private val mantle=Path().apply {
        moveTo(-.335f,-.246f); lineTo(-.176f,-.394f); lineTo(.106f,-.411f)
        lineTo(.242f,-.329f); lineTo(.131f,-.251f); lineTo(-.042f,-.265f)
        lineTo(-.174f,-.181f); close()
    }
    private val facet=Path().apply {
        moveTo(-.173f,-.395f); lineTo(-.068f,-.274f); lineTo(-.179f,-.209f)
        lineTo(-.296f,-.25f); close()
        moveTo(.108f,-.393f); lineTo(.220f,-.327f); lineTo(.114f,-.264f)
        lineTo(.030f,-.270f); close()
    }
    private val rim=Path().apply {
        moveTo(-.348f,-.248f); lineTo(-.197f,-.414f)
        lineTo(.107f,-.431f); lineTo(.273f,-.335f)
        moveTo(-.170f,-.396f); lineTo(-.069f,-.274f); lineTo(.027f,-.274f)
    }
    private val talons=Path().apply {
        moveTo(-.323f,-.111f); lineTo(-.375f,-.031f); lineTo(-.219f,-.031f)
        lineTo(-.187f,-.089f); close()
        moveTo(.210f,-.126f); lineTo(.184f,-.031f); lineTo(.330f,-.031f)
        lineTo(.368f,-.073f); close()
    }
    // Three separated silhouettes, not a color-only warning. Their static peaks fit the old outline.
    private val warningCrest=Path().apply {
        moveTo(-.293f,-.324f); lineTo(-.179f,-.525f); lineTo(-.087f,-.376f); close()
        moveTo(-.109f,-.414f); lineTo(.024f,-.549f); lineTo(.112f,-.411f); close()
        moveTo(.101f,-.402f); lineTo(.225f,-.506f); lineTo(.290f,-.332f); close()
    }

    fun draw(c:Canvas,x:Float,floor:Float,tile:Float,warning:Boolean,crestExtension:Float=0f,
             scuttle:Float=0f,facingLeft:Boolean=false,ambientMantleLift:Float=0f) {
        if(!x.isFinite() || !floor.isFinite() || tile !in 4f..256f) return
        val checkpoint=c.save()
        try {
            c.translate(x,floor)
            c.scale(if(facingLeft) -tile else tile,tile)
            paint.style=Paint.Style.FILL
            paint.color=if(warning) 0xff724451.toInt() else 0xff514461.toInt()
            c.drawPath(talons,paint)
            val scuttleAlpha=limbPose.write(scuttle,limbSegments)
            if(scuttleAlpha!=0) {
                paint.style=Paint.Style.STROKE
                paint.strokeWidth=.025f
                paint.strokeCap=Paint.Cap.ROUND
                paint.color=if(warning) 0xffefad8b.toInt() else 0xffbba8e5.toInt()
                paint.alpha=scuttleAlpha
                c.drawLines(limbSegments,paint)
                paint.alpha=255
                paint.style=Paint.Style.FILL
            }
            if(warning) {
                paint.color=WARN_RIDGE
                val extension=if(crestExtension.isFinite()) crestExtension.coerceIn(0f,1f) else 0f
                if(extension==0f) {
                    c.drawPath(warningCrest,paint)
                } else {
                    // Local origin is the fixed floor; only the reused crest rises.
                    val crestCheckpoint=c.save()
                    try {
                        c.scale(1f,1f+.18f*extension)
                        c.drawPath(warningCrest,paint)
                    } finally {
                        c.restoreToCount(crestCheckpoint)
                    }
                }
            }
            paint.color=if(warning) 0xff442b3b.toInt() else 0xff2c233d.toInt()
            c.drawPath(shell,paint)
            val lift=if (!warning && scuttle==0f && ambientMantleLift.isFinite())
                ambientMantleLift.coerceIn(0f,1f/64f) else 0f
            if (lift == 0f) {
                drawMantle(c,warning)
            } else {
                val mantleCheckpoint=c.save()
                try {
                    c.translate(0f,-lift)
                    drawMantle(c,warning)
                } finally {
                    c.restoreToCount(mantleCheckpoint)
                }
            }
            paint.style=Paint.Style.FILL
            paint.color=0xff21182c.toInt()
            c.drawOval(.143f,-.243f,.287f,-.139f,paint)
            paint.color=EYE
            c.drawCircle(.228f,-.188f,.027f,paint)
        } finally {
            c.restoreToCount(checkpoint)
        }
    }
    private fun drawMantle(c:Canvas,warning:Boolean) {
        paint.color=if(warning) WARN_PLATE else GUARD_PLATE
        c.drawPath(mantle,paint)
        paint.color=if(warning) 0xffefad8b.toInt() else 0xffbba8e5.toInt()
        c.drawPath(facet,paint)
        paint.strokeWidth=.016f
        paint.strokeCap=Paint.Cap.ROUND
        paint.strokeJoin=Paint.Join.ROUND
        paint.style=Paint.Style.STROKE
        paint.color=if(warning) 0xffefb092.toInt() else 0xffc1b1e6.toInt()
        c.drawPath(rim,paint)
    }

}
