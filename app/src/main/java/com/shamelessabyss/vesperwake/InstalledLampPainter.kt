package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/**
 * A fitted player-placed lamp only. Caller must already have passed explicit installed
 * provenance through the frame. This painter never inspects or infers nearby ore.
 */
internal class InstalledLampPainter {
    private val bracket=Path().apply {
        moveTo(-.36f,-.23f); lineTo(-.25f,-.23f); lineTo(-.25f,-.10f)
        lineTo(.25f,-.10f); lineTo(.25f,-.23f); lineTo(.36f,-.23f)
        lineTo(.36f,.25f); lineTo(-.36f,.25f); close()
    }
    private val panel=Path().apply {
        moveTo(-.25f,-.055f); lineTo(.25f,-.055f)
        lineTo(.25f,.115f); lineTo(-.25f,.115f); close()
        // Tiny squared feet are part of the fitting, not extra mineral units.
        moveTo(-.29f,.175f); lineTo(-.17f,.175f); lineTo(-.17f,.22f); lineTo(-.29f,.22f); close()
        moveTo(.17f,.175f); lineTo(.29f,.175f); lineTo(.29f,.22f); lineTo(.17f,.22f); close()
    }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    /** Center on the world tile, never the tap or selected HUD location. */
    fun draw(canvas:Canvas,centerX:Float,centerY:Float,tile:Float):Boolean {
        if(!centerX.isFinite() || !centerY.isFinite() || !tile.isFinite() || tile !in 14f..256f) return false
        val saved=canvas.save()
        try {
            canvas.translate(centerX,centerY)
            canvas.scale(tile,tile)
            paint.color=0xff262133.toInt()
            canvas.drawPath(bracket,paint)
            paint.color=0xfff2d3a0.toInt()
            canvas.drawPath(panel,paint)
        } finally {
            canvas.restoreToCount(saved)
        }
        return true
    }
}
