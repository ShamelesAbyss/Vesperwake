package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Stationary stamp: pose follows actual guard/phase state, not time or visual noise. */
internal class BellBelowPainter {
    private val dome=Path().apply {
        moveTo(-.14f,-.92f); lineTo(.14f,-.92f); lineTo(.2f,-.73f)
        cubicTo(.65f,-.69f,.59f,-.21f,.73f,.13f)
        lineTo(.98f,.48f); lineTo(.98f,.61f); lineTo(-.98f,.61f); lineTo(-.98f,.48f)
        lineTo(-.73f,.13f); cubicTo(-.59f,-.21f,-.65f,-.69f,-.2f,-.73f); close()
    }
    private val inner=Path().apply {
        moveTo(-.58f,.39f); quadTo(0f,.29f,.58f,.39f)
        moveTo(-.83f,.51f); lineTo(.83f,.51f)
    }
    private val closed=Path().apply {
        moveTo(-.35f,-.11f); lineTo(-.11f,.12f); lineTo(-.35f,.33f)
        moveTo(.35f,-.11f); lineTo(.11f,.12f); lineTo(.35f,.33f)
    }
    private val open=Path().apply {
        moveTo(-.29f,-.12f); lineTo(-.45f,.12f); lineTo(-.29f,.32f)
        moveTo(.29f,-.12f); lineTo(.45f,.12f); lineTo(.29f,.32f)
    }
    private val clapper=Path().apply {
        moveTo(0f,.64f); lineTo(.21f,.83f); lineTo(0f,1.02f); lineTo(-.21f,.83f); close()
    }
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND
    }

    /** [u] is one tile; [resonance] is actual bounded count (zero through four ribs). */
    fun draw(canvas:Canvas,x:Float,y:Float,u:Float,resonance:Int,guardWindow:Boolean) {
        if(!x.isFinite() || !y.isFinite() || !u.isFinite() || u<3f) return
        val checkpoint=canvas.save()
        try {
            canvas.translate(x,y)
            val s=u.coerceAtMost(256f)
            canvas.scale(s,s)
            fill(0xff18162b.toInt()); canvas.drawPath(dome,ink)
            val edge=if(guardWindow) 0xfff6e4bf.toInt() else 0xffb9c7f4.toInt()
            stroke(edge,.08f); canvas.drawPath(dome,ink)
            stroke(0xff8798c9.toInt(),.062f); canvas.drawPath(inner,ink)
            // Bright brackets open outward during the response window; no color matching needed.
            stroke(edge,.102f); canvas.drawPath(if(guardWindow) open else closed,ink)
            fill(edge); canvas.drawPath(clapper,ink)
            val ribs=resonance.coerceIn(0,4)
            if(u>=8f) {
                for(i in 0 until ribs) {
                    val a=(i-(ribs-1)*.5f)*.22f
                    canvas.drawRoundRect(a-.034f,-.55f,a+.034f,-.31f,.028f,.028f,ink)
                }
            }
        } finally {
            canvas.restoreToCount(checkpoint)
        }
    }

    private fun fill(color:Int) { ink.style=Paint.Style.FILL; ink.color=color }
    private fun stroke(color:Int,width:Float) { ink.style=Paint.Style.STROKE; ink.color=color; ink.strokeWidth=width }
}
