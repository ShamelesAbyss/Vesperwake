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
    // One low, cool reflection on the lower edge of the installed housing.
    // It stays inside the fitting and does not behave like a light or a liquid.
    private val wetEdge=Path().apply {
        moveTo(-.21f,.129f); lineTo(.20f,.125f)
        lineTo(.13f,.166f); lineTo(-.17f,.168f); close()
    }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    /** Center on the world tile, never the tap or selected HUD location. */
    fun draw(canvas:Canvas,centerX:Float,centerY:Float,tile:Float,rainExposed:Boolean=false):Boolean {
        if(!centerX.isFinite() || !centerY.isFinite() || !tile.isFinite() || tile !in 8f..256f) return false
        // Keep installed lamps distinct from natural ore even below bracket detail size.
        if(tile<14f) {
            paint.color=0xff262133.toInt()
            canvas.drawRect(centerX-tile*.34f,centerY-tile*.21f,centerX+tile*.34f,centerY+tile*.21f,paint)
            paint.color=0xfff2d3a0.toInt()
            canvas.drawRect(centerX-tile*.29f,centerY-tile*.1125f,centerX+tile*.29f,centerY+tile*.1125f,paint)
            return true
        }
        val saved=canvas.save()
        try {
            canvas.translate(centerX,centerY)
            canvas.scale(tile,tile)
            paint.color=0xff262133.toInt()
            canvas.drawPath(bracket,paint)
            paint.color=0xfff2d3a0.toInt()
            canvas.drawPath(panel,paint)
            if(rainExposed && tile>=28f) {
                paint.color=0xb397a9a6.toInt()
                canvas.drawPath(wetEdge,paint)
            }
        } finally {
            canvas.restoreToCount(saved)
        }
        return true
    }
}
