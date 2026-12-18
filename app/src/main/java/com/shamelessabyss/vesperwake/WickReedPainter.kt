package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Two original mirrored silhouettes. No world reads or per-stamp allocation. */
internal class WickReedPainter {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND }
    private val leaves=Path().apply {
        moveTo(-.28f,-.02f); quadTo(-.30f,-.23f,-.43f,-.39f)
        quadTo(-.23f,-.42f,-.16f,-.16f)
        quadTo(-.25f,-.51f,-.11f,-.70f)
        quadTo(-.03f,-.55f,-.06f,-.22f)
        quadTo(.03f,-.59f,.28f,-.63f)
        quadTo(.23f,-.44f,.05f,-.18f)
        quadTo(.28f,-.37f,.42f,-.27f)
        quadTo(.24f,-.10f,.22f,-.02f); close()
    }
    private val ribs=Path().apply {
        moveTo(-.22f,-.04f); quadTo(-.24f,-.25f,-.40f,-.37f)
        moveTo(-.12f,-.04f); quadTo(-.17f,-.34f,-.11f,-.62f)
        moveTo(-.01f,-.04f); quadTo(.07f,-.40f,.23f,-.58f)
        moveTo(.08f,-.04f); quadTo(.20f,-.23f,.37f,-.26f)
    }
    fun draw(c:Canvas,variant:Int,x:Float,y:Float,tile:Float,swayDegrees:Float=0f) {
        if(variant !in 0..1 || !x.isFinite() || !y.isFinite() || !tile.isFinite() || tile !in 14f..256f) return
        val restore=c.save()
        try {
            c.translate(x+tile*.5f,y)
            c.rotate(if(swayDegrees.isFinite()) swayDegrees.coerceIn(-6f,6f) else 0f)
            c.scale(if(variant==0) tile else -tile,tile)
            p.style=Paint.Style.FILL
            p.color=0xff528775.toInt()
            c.drawPath(leaves,p)
            p.style=Paint.Style.STROKE
            p.strokeWidth=.044f
            p.color=0xff9bc4a5.toInt()
            c.drawPath(ribs,p)
        } finally { c.restoreToCount(restore) }
    }
}
