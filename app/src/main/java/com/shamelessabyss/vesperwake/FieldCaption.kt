// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.NightLayout

/** The same stepped violet enamel and warm metal as the deck, encoded directly
 * into the existing Vulkan batch. No new touch regions or caption timers. */
internal object FieldCaption {
    const val GOLD=0xffffcc79.toInt()
    const val PEARL=0xffffebc6.toInt()
    const val JADE=0xffa4efda.toInt()
    private const val HUD=LumenQuadBatch.FLAG_CRITICAL

    // A complete stepped keyline in six quads. The inner steps follow the
    // outer profile even at fractional display densities.
    fun frame(b:LumenQuadBatch,l:Float,t:Float,r:Float,bottom:Float,d:Float,trim:Int) {
        if(r<=l || bottom<=t || d<=0f)return
        val notch=minOf(4*d,(r-l)*.1f,(bottom-t)*.15f)
        val rim=minOf(maxOf(1f,d),notch*.5f)
        fun step(inset:Float,top:Int,foot:Int) {
            val x=notch+inset
            b.gradient(l+x,t+inset,r-x,bottom-inset,top,foot,HUD)
            b.gradient(l+inset,t+x,l+x,bottom-x,top,foot,HUD)
            b.gradient(r-x,t+x,r-inset,bottom-x,top,foot,HUD)
        }
        step(0f,trim,if(trim==GOLD)0xffae734e.toInt() else 0xff64547e.toInt())
        step(rim,0xff332743.toInt(),0xff18132b.toInt())
    }

    // Three non-overlapping pieces of glass plus at most two hairlines.
    // Replaces a five-quad square panel, or a four-quad action tab.
    fun enamel(b:LumenQuadBatch,l:Float,t:Float,r:Float,bottom:Float,d:Float,
               trim:Int,flags:Int=HUD,alpha:Int=255,tab:Boolean=false) {
        if(r<=l || bottom<=t || d<=0f || alpha<=0)return
        val s=minOf(d*3,(bottom-t)*.17f,(r-l)*.09f)
        val line=minOf(maxOf(1f,d*.85f),s*.55f)
        val topInk=((alpha*235/255) shl 24) or 0x302344
        val lowInk=((alpha*242/255) shl 24) or 0x19142b
        val rim=trim and 0xffffff
        b.gradient(l+s,t,r-s,bottom,topInk,lowInk,flags)
        b.gradient(l,t+s,l+s,bottom-s,topInk,lowInk,flags)
        b.gradient(r-s,t+s,r,bottom-s,topInk,lowInk,flags)
        b.rect(l+s,t,r-s,t+line,((alpha*207/255) shl 24) or rim,flags)
        if(!tab)b.rect(l+s,bottom-line,r-s,bottom,((alpha*111/255) shl 24) or rim,flags)
    }

    /** The inset, fade and glyphs still belong to the caller. With a saturated
     * scene keep the original single contrast quad and spend nothing on trim. */
    fun backing(b:LumenQuadBatch,l:Float,t:Float,r:Float,bottom:Float,d:Float,
                trim:Int,glyphs:Int,alpha:Int=255) {
        if(b.canFitScene(5+glyphs))
            enamel(b,l,t,r,bottom,d,trim,0,alpha)
        else b.rect(l,t,r,bottom,((alpha*220/255) shl 24) or 0x21182f,HUD)
    }

    // On Sightline, try the free part of the portrait row before putting
    // a place name across the canopy. Keep the full life plaque, every
    // custom touch box and the original text size. Negative means no fit.
    fun arrivalX(deck:NightLayout,len:Float,em:Float,gap:Float):Float {
        // Dragging both controls down must not turn a warning row into a header.
        val headerEnd=deck.sightline?.y ?: return -1f
        if(!deck.upper || len<=0f || em<=0f || gap<=0f)return -1f
        val head=deck.boxes[0]
        val belt=deck.boxes[1]
        if(head.y<0 || head.y+head.h>minOf(belt.y,headerEnd) || em+4*gap>head.h)return -1f
        val start=head.x+head.w+deck.unit*3.65f+gap*2
        val end=deck.textRight-gap
        if(start>end-len)return -1f
        val x=((deck.width-len)*.5f).coerceIn(start,end-len)
        for(i in 1 until deck.boxes.size) {
            val b=deck.boxes[i]
            if(b.w>0 && b.h>0 && b.y<head.y+head.h && b.y+b.h>head.y &&
                b.x<x+len+2*gap && b.x+b.w>x-2*gap)return -1f
        }
        return x
    }

    // A docked belt leaves the far bank clear on many layouts. Move only
    // routine Grove guidance there. Keep the complete caption, same glyphs
    // and a legible type size or use the original lane without clipping.
    fun groveAside(b:LumenQuadBatch,font:LumenUiAtlas,text:String,d:Float,
                   deck:NightLayout,space:FieldNoticeSpace?):Int? {
        if(deck.sightline==null || !deck.upper || d<=0f || text.isBlank())return null
        val belt=deck.boxes[1]
        val gap=4*d
        if(belt.y<deck.unit+gap || belt.y+belt.h>2*deck.unit+gap*2+2)return null
        val right=belt.x<deck.width/2
        val width=deck.width*.335f
        val left=if(right)deck.width-gap-width else gap
        val end=left+width
        for(box in deck.boxes) {
            if(box.w>0 && box.h>0 && box.x<end+gap && box.x+box.w>left-gap &&
                box.y<belt.y+belt.h && box.y+box.h>belt.y)return null
        }
        val advance=font.glyph('M').advance/font.lineHeightPx
        val preferred=12f*d
        var longest=text.length
        var cut=0
        if(longest*preferred*advance>width-2*gap) {
            for(i in 1 until text.lastIndex)if(text[i]==' ' && text[i-1]!=' ' && text[i+1]!=' ') {
                val columns=maxOf(i,text.lastIndex-i)
                if(columns<longest){cut=i; longest=columns}
            }
        }
        val lines=if(cut==0)1f else 2.25f
        val em=minOf(preferred,(width-2*gap)/(longest*advance),(belt.h-2*gap)/lines)
        if(em<10.5f*d)return null
        val step=em*advance
        val middle=left+width*.5f
        val x=middle-longest*step*.5f
        val y=belt.y+(belt.h-em*lines)*.5f
        space?.reserve(x-gap,y-gap,left+end-x+gap,y+em*lines+gap)
        backing(b,x-gap,y-gap,left+end-x+gap,y+em*lines+gap,d,JADE,text.length)
        val before=b.count
        if(cut==0)b.text(font,text,x,y,em,PEARL,HUD) else {
            b.textRun(font,text,0,cut,middle-cut*step*.5f,y,em,PEARL,HUD)
            b.textRun(font,text,cut+1,text.length,middle-(text.lastIndex-cut)*step*.5f,
                y+em*1.25f,em,PEARL,HUD)
        }
        return b.count-before
    }

    /** Keep every visible glyph, including the separator. On narrow displays
     * wrap a long instruction only when the space above the Hero allows it.
     * Return the glyph count alone for the build-receipt presentation check. */
    fun status(b:LumenQuadBatch,font:LumenUiAtlas,text:String,width:Int,scale:Float,
               center:Float,y:Float,availableBelow:Float,priority:Boolean,
               space:FieldNoticeSpace?):Int {
        if(width<=0 || scale<=0f || text.isEmpty())return 0
        val advance=font.glyph('M').advance/font.lineHeightPx
        val pad=minOf(4*scale,width*.03f)
        val cap=width*.88f
        val preferred=scale*if(priority)13f else 12f
        val split=text.indexOf("   /   ")
        val paired=split>0 && split+7<text.length
        // The old fixed-width seven-cell gutter swallowed four extra columns.
        val cells=if(paired)text.length-4 else text.length
        var em=minOf(preferred,cap/(advance*cells))
        var cut=0
        var longest=cells
        if(em<10.5f*scale && availableBelow>=preferred*2.25f) {
            for(i in 1 until text.lastIndex)if(text[i]==' ' && text[i-1]!=' ' && text[i+1]!=' ') {
                val columns=maxOf(i,text.lastIndex-i)
                if(columns<longest) {
                    longest=columns
                    cut=i
                }
            }
            if(cut>0)em=minOf(preferred,cap/(advance*longest))
        }
        val step=advance*em
        val span=longest*step
        val x=(center-span*.5f).coerceIn(pad,maxOf(pad,width-span-pad))
        val end=y+if(cut==0)em else em*2.25f
        val edge=if(priority)GOLD else JADE
        space?.reserve(x-pad,y-pad,x+span+pad,end+pad)
        backing(b,x-pad,y-pad,x+span+pad,end+pad,scale,edge,text.length)
        val before=b.count
        when {
            cut>0 -> {
                b.textRun(font,text,0,cut,x+(span-cut*step)*.5f,y,em,PEARL,HUD)
                b.textRun(font,text,cut+1,text.length,x+(span-(text.lastIndex-cut)*step)*.5f,
                    y+em*1.25f,em,PEARL,HUD)
            }
            paired -> {
                b.textRun(font,text,0,split,x,y,em,edge,HUD)
                b.textRun(font,text,split+3,split+4,x+step*(split+1),y,em,GOLD,HUD)
                b.textRun(font,text,split+7,text.length,x+step*(split+3),y,em,PEARL,HUD)
            }
            else -> b.text(font,text,x,y,em,PEARL,HUD)
        }
        return b.count-before
    }
}
