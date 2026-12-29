package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import com.shamelessabyss.vesperwake.core.HotbarGlyph

/** Visual cell only. Input layout owns hit zones and accessibility nodes. */
internal class HotbarGlyphPainter {
    private val path=Path()
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    fun draw(c:Canvas,left:Float,top:Float,size:Float,glyph:HotbarGlyph,selected:Boolean,unavailable:Boolean,
             focused:Boolean=false,badge:Drawable?=null,weapon:Boolean=false,pressed:Boolean=false) {
        if(!size.isFinite() || size<=0f || !left.isFinite() || !top.isFinite()) return
        val edge=size*.075f
        p.style=Paint.Style.FILL
        val quiet=badge!=null && unavailable && !selected && !focused
        p.color=when {
            pressed -> 0xff553e67.toInt()
            quiet -> 0x6a211d32
            selected -> 0xef342747.toInt()
            else -> 0xd0201831.toInt()
        }
        path.fieldCut(left+edge,top+edge,left+size-edge,top+size-edge,size*.12f)
        c.drawPath(path,p)
        if(!quiet) {
            p.color=if(pressed)0x554e3464 else 0x25ffedce
            c.drawRect(left+size*.25f,top+size*.14f,left+size*.75f,top+size*.165f,p)
        }
        p.color=if(pressed)0xffa7ffeb.toInt() else if(selected) 0xffffd6a5.toInt() else if(quiet)0x587e6a91 else 0xaa9b83b3.toInt()
        p.style=Paint.Style.STROKE
        p.strokeWidth=size*(if(selected) .07f else .025f)
        c.drawPath(path,p)
        if(badge!=null) {
            // Shared illustrated Pack badges. Keep the counter and active
            // chevron clear of the central silhouette even at 48 dp.
            val focus=if(quiet).48f else if(weapon).78f else .68f
            val shift=if(glyph==HotbarGlyph.PICK)0f else -.055f
            val x=left+size*(.5f-focus/2)
            val y=top+size*(.5f-focus/2+shift)
            val span=(size*focus).toInt()
            badge.setBounds(x.toInt(),y.toInt(),x.toInt()+span,y.toInt()+span)
            badge.alpha=if(quiet)128 else 255
            badge.draw(c)
            if(selected) {
                p.style=Paint.Style.FILL
                p.color=0xffffce79.toInt()
                val cx=left+size*.5f
                for(i in 0..2) {
                    val half=size*(.095f-i*.031f)
                    val ty=top+size*(.055f+i*.03f)
                    c.drawRect(cx-half,ty,cx+half,ty+size*.032f,p)
                }
            }
            if(focused)drawFocus(c,left,top,size)
            return
        }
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
