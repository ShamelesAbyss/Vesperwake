package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.HotbarGlyph

/** Visual cell only. Input layout owns hit zones and accessibility nodes. */
internal class HotbarGlyphPainter {
    private val path=Path()
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    fun draw(c:Canvas,left:Float,top:Float,size:Float,glyph:HotbarGlyph,selected:Boolean,unavailable:Boolean,focused:Boolean=false) {
        if(!size.isFinite() || size<=0f || !left.isFinite() || !top.isFinite()) return
        val edge=size*.075f
        p.style=Paint.Style.FILL
        p.color=0xd0201831.toInt()
        c.drawRoundRect(left,top,left+size,top+size,size*.16f,size*.16f,p)
        p.color=if(selected) 0xffffd6a5.toInt() else 0xaa9b83b3.toInt()
        p.style=Paint.Style.STROKE
        p.strokeWidth=size*(if(selected) .07f else .025f)
        c.drawRoundRect(left+edge,top+edge,left+size-edge,top+size-edge,size*.15f,size*.15f,p)
        val inset=size*.20f
        val span=size-2*inset
        path.rewind()
        path.moveTo(left+inset+span*glyph.x(0),top+inset+span*glyph.y(0))
        for(i in 1 until glyph.vertexCount) path.lineTo(left+inset+span*glyph.x(i),top+inset+span*glyph.y(i))
        path.close()
        p.style=Paint.Style.STROKE
        p.strokeWidth=size*.07f
        p.strokeJoin=Paint.Join.ROUND
        p.color=0xff100d1c.toInt()
        c.drawPath(path,p)
        p.style=Paint.Style.FILL
        p.color=if(unavailable) 0xff9490a3.toInt() else glyph.fill
        c.drawPath(path,p)
        if(unavailable){
            p.strokeWidth=size*.046f
            p.color=0xfff4a5b4.toInt()
            c.drawLine(left+size*.22f,top+size*.78f,left+size*.78f,top+size*.22f,p)
        }
        if(focused) drawFocus(c,left,top,size)
    }

    private fun drawFocus(c:Canvas,left:Float,top:Float,size:Float) {
        // Four open brackets never imitate the continuous amber equipped border.
        val inset=size*.11f
        val run=size*.14f
        path.rewind()
        for(ix in 0..1) for(iy in 0..1) {
            val sx=if(ix==0) 1f else -1f
            val sy=if(iy==0) 1f else -1f
            val x=left+if(ix==0) inset else size-inset
            val y=top+if(iy==0) inset else size-inset
            path.moveTo(x+sx*run,y)
            path.lineTo(x,y)
            path.lineTo(x,y+sy*run)
        }
        p.style=Paint.Style.STROKE
        p.strokeWidth=size*.095f; p.color=0xff100d1c.toInt()
        c.drawPath(path,p)
        p.strokeWidth=size*.052f; p.color=0xffa9e7ce.toInt()
        c.drawPath(path,p)
    }
}
