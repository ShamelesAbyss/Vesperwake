package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Rect
import kotlin.math.abs

/** Draw-only worker quote. Caller owns readiness, frame lifetime and a rectangular game clip. */
internal class SwitchbackTargetPainter {
    private val glyph=BuildTargetPainter()
    private val clip=Rect()

    /** False paints nothing; true paints the complete footprint with no inferred validity. */
    fun draw(canvas:Canvas,anchorLeft:Float,anchorTop:Float,tilePx:Float,direction:Int,
             playLeft:Float,playTop:Float,playRight:Float,playBottom:Float,ready:Boolean):Boolean {
        if(direction!=-1 && direction!=1 || tilePx !in 8f..256f ||
            !bounded(anchorLeft) || !bounded(anchorTop) || !bounded(playLeft) || !bounded(playTop) ||
            !bounded(playRight) || !bounded(playBottom) || playLeft>=playRight || playTop>=playBottom) return false
        val nextLeft=anchorLeft+direction*tilePx
        val upper=anchorTop-tilePx
        val left=minOf(anchorLeft,nextLeft)
        val right=maxOf(anchorLeft,nextLeft)+tilePx
        val bottom=anchorTop+tilePx
        if(left<playLeft || upper<playTop || right>playRight || bottom>playBottom ||
            !canvas.getClipBounds(clip) || left<clip.left || upper<clip.top ||
            right>clip.right || bottom>clip.bottom) return false
        glyph.draw(canvas,anchorLeft,anchorTop,tilePx,ready)
        glyph.draw(canvas,nextLeft,anchorTop,tilePx,ready)
        glyph.draw(canvas,nextLeft,upper,tilePx,ready)
        return true
    }

    private fun bounded(value:Float)=abs(value)<=1_048_576f
}
