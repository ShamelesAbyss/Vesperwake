package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import com.shamelessabyss.vesperwake.core.LandmarkKind

/** World-space registration marks: no animation, external assets, or state mutation. */
internal class FieldLandmarkPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND }

    fun draw(canvas:Canvas,kind:LandmarkKind,left:Float,top:Float,tile:Float) {
        if(!left.isFinite() || !top.isFinite() || !tile.isFinite() || tile<12f) return
        val checkpoint=canvas.save()
        try {
            canvas.translate(left,top)
            canvas.scale(tile,tile)
            paint.strokeWidth=.055f
            when(kind) {
                LandmarkKind.CHIME_ARCH -> {
                    // Two shoulder marks point inward at the actual lumen, never painted across the opening.
                    paint.color=0xffd9eafa.toInt()
                    canvas.drawLine(-.67f,.81f,-.32f,.54f,paint)
                    canvas.drawLine(1.67f,.81f,1.32f,.54f,paint)
                    canvas.drawCircle(-.67f,.81f,.045f,paint)
                    canvas.drawCircle(1.67f,.81f,.045f,paint)
                }
                LandmarkKind.LANTERN_PERCH -> {
                    // Amber lantern cradle and a separate pale stem against the actual moss tile.
                    paint.color=0xffffdf91.toInt()
                    canvas.drawLine(.18f,.07f,.5f,.37f,paint)
                    canvas.drawLine(.5f,.37f,.82f,.07f,paint)
                    paint.color=0xffdef9c6.toInt()
                    canvas.drawLine(1.5f,.81f,1.5f,.43f,paint)
                    canvas.drawLine(1.5f,.57f,1.69f,.43f,paint)
                }
            }
        } finally { canvas.restoreToCount(checkpoint) }
    }
}
