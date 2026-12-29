// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

/** The same two brass steps frame a page, a belt slot and an action cue.
 * Callers own the path and the touch bounds. No layout or bitmap work here. */
internal fun Path.fieldCut(l:Float,t:Float,r:Float,b:Float,radius:Float) {
    rewind()
    if(l>=r || t>=b)return
    val span=minOf(radius,(r-l)*.5f,(b-t)*.5f)
    val nib=span*.45f
    moveTo(l+span,t)
    lineTo(r-span,t);lineTo(r-span,t+nib);lineTo(r-nib,t+nib)
    lineTo(r-nib,t+span);lineTo(r,t+span);lineTo(r,b-span)
    lineTo(r-nib,b-span);lineTo(r-nib,b-nib);lineTo(r-span,b-nib)
    lineTo(r-span,b);lineTo(l+span,b);lineTo(l+span,b-nib)
    lineTo(l+nib,b-nib);lineTo(l+nib,b-span);lineTo(l,b-span)
    lineTo(l,t+span);lineTo(l+nib,t+span);lineTo(l+nib,t+nib)
    lineTo(l+span,t+nib);close()
}

/** Artwork for the expedition journal. No bitmap scaling, timers or additional touch surfaces. */
internal class VesperSurface(context:Context, private val kind:Kind):Drawable() {
    enum class Kind { FRAME, ACTION, KEY, MENU, INK, PICKER, PAGE, CURRENT, PORTRAIT, DECK }
    private val density=context.resources.displayMetrics.density
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline=Path()
    private var w=0f
    private var h=0f
    private var wash:LinearGradient?=null
    private var lit=false
    private var down=false
    private var chosen=false
    private var enabled=true
    private var opacity=255

    override fun getPadding(padding:Rect):Boolean {
        if(kind!=Kind.FRAME)return super.getPadding(padding)
        val pad=(density*9+.5f).toInt()
        padding.set(pad,pad*2,pad,pad)
        return true
    }
    override fun isStateful()=kind!=Kind.FRAME && kind!=Kind.PORTRAIT
    override fun onStateChange(state:IntArray):Boolean {
        val active=android.R.attr.state_enabled in state
        val focus=android.R.attr.state_focused in state || android.R.attr.state_hovered in state
        val press=android.R.attr.state_pressed in state
        val equipped=kind==Kind.DECK && (android.R.attr.state_activated in state ||
            android.R.attr.state_selected in state)
        if(enabled==active && lit==focus && down==press && equipped==chosen)return false
        chosen=equipped
        enabled=active
        lit=focus
        down=press
        shade()
        invalidateSelf()
        return true
    }
    override fun onBoundsChange(bounds:Rect) {
        w=bounds.width()/density
        h=bounds.height()/density
        shade()
    }

    private fun shade() {
        if(h<=0f || w<=0f)return
        val colors=when {
            kind==Kind.FRAME -> intArrayOf(0xff2b2241.toInt(),0xff19172c.toInt(),0xff171322.toInt())
            kind==Kind.PORTRAIT -> intArrayOf(0xff1a2146.toInt(),0xff514b82.toInt(),0xffdc8e8c.toInt(),0xff503f68.toInt())
            !enabled && kind!=Kind.CURRENT -> intArrayOf(0xff2c263a.toInt(),0xff211b30.toInt())
            down -> intArrayOf(0xff2e223f.toInt(),0xff5e406d.toInt())
            kind==Kind.CURRENT -> intArrayOf(0xff234248.toInt(),0xff1b273a.toInt())
            kind==Kind.INK -> intArrayOf(0xff110f20.toInt(),0xff211b32.toInt())
            kind==Kind.ACTION || chosen -> intArrayOf(0xff24505b.toInt(),0xff183445.toInt())
            kind==Kind.PAGE -> intArrayOf(0xff29223c.toInt(),0xff1f1a32.toInt())
            kind==Kind.DECK -> intArrayOf(0xe92d233e.toInt(),0xe019152a.toInt())
            kind==Kind.MENU -> intArrayOf(0xff332844.toInt(),0xff21192f.toInt())
            else -> intArrayOf(0xff443455.toInt(),0xff302443.toInt())
        }
        wash=LinearGradient(0f,0f,0f,h,colors,null,Shader.TileMode.CLAMP)
    }

    // A stepped cut at each corner leaves room for brass pins on narrow controls.
    private fun cut(p:Float,r:Float) {
        outline.fieldCut(p,p,w-p,h-p,r)
    }
    private fun Canvas.stroke(color:Int,size:Float) {
        ink.color=color
        ink.style=Paint.Style.STROKE
        ink.strokeWidth=size
        drawPath(outline,ink)
        ink.style=Paint.Style.FILL
    }
    private fun Canvas.gem(x:Float,y:Float,r:Float,color:Int) {
        ink.color=color
        outline.rewind()
        outline.moveTo(x-r,y); outline.lineTo(x,y-r*1.3f)
        outline.lineTo(x+r,y); outline.lineTo(x,y+r*1.3f)
        outline.close()
        drawPath(outline,ink)
    }
    private fun Canvas.frontispiece() {
        val mid=w*.5f
        val gold=0xffffcf87.toInt()
        cut(5f,8f)
        stroke(0x8887759c.toInt(),.8f)
        for(side in 0..1) {
            save()
            if(side==1)scale(-1f,1f,mid,0f)
            gem(10f,10f,2.3f,gold)
            gem(10f,h-10f,2.3f,gold)
            if(mid>64f) {
                ink.color=0xff302140.toInt()
                drawRect(mid-37f,3f,mid,10f,ink)
                ink.color=0xffba8656.toInt()
                drawRect(mid-36f,7f,mid-6f,8f,ink)
                for(i in 0..2) {
                    val x=mid-11f-i*7
                    val y=4f+i*.8f
                    ink.color=if(i==0)0xff87decc.toInt() else 0xff57999e.toInt()
                    drawRect(x-4,y-1,x-1,y+1,ink)
                    drawRect(x-2,y,x+1,y+2,ink)
                    drawRect(x,y+2,x+2,y+3,ink)
                }
                gem(mid-39f,7.5f,1.8f,gold)
                gem(mid-12f,11.5f,1.4f,gold)
            }
            restore()
        }
        gem(mid,8f,6f,gold)
        gem(mid,8f,4.5f,0xff371d40.toInt())
        gem(mid,8f,2.6f,0xff97f6dd.toInt())
    }

    /** Layered pines frame the live Hero sprite. The center stays clear at all aspect ratios. */
    private fun Canvas.gloaming() {
        save()
        clipPath(outline)
        val u=minOf(h,w)/110f
        for(i in 1..39) {
            val x=w*((i*97+17)%251)/251f
            val y=h*((i*i*37+i*17)%317)/540f
            if(i%5==0)gem(x,y,u*1.3f,0xffffe3ab.toInt()) else {
                ink.color=0xffe4cfff.toInt()
                drawRect(x,y,x+u,y+u,ink)
            }
        }
        val moonY=h*if(h>w).17f else .30f
        ink.color=0x33ffd5ad
        drawCircle(w*.76f,moonY,14*u,ink)
        ink.color=0xffffd49e.toInt()
        drawCircle(w*.76f,moonY,9*u,ink)
        ink.color=0xff665681.toInt()
        drawCircle(w*.76f+3*u,moonY-2*u,7*u,ink)
        for(i in 1..5) {
            val x=w*((i*51)%233)/233f
            val y=h*(.26f+((i*7)%5)*.08f)
            ink.color=0x44ffb49f
            drawRect(x-u*12,y,x+u*12,y+u,ink)
            drawRect(x-u*7,y-u,x+u*5,y,ink)
            drawRect(x-u*4,y-u*2,x+u*2,y-u,ink)
        }
        // Same integer pixel scale as HeroPreview. Anchor the ground beneath
        // the boots even when the Fold gives us a tall, narrow portrait.
        val pixel=maxOf(1,minOf(bounds.width()/36,bounds.height()/52))/this@VesperSurface.density
        val ground=h*.5f+22*pixel
        for(layer in 0..1) {
            ink.color=if(layer==0)0xff493b68.toInt() else 0xff26213e.toInt()
            val floor=ground-u*(if(layer==0)13 else 4)
            drawRect(0f,floor,w,h,ink)
            val count=if(h>w)12 else 24
            for(i in 0..count) {
                val x=w*(i+.55f*layer)/count
                val edge=.23f+kotlin.math.abs(x/w-.5f)*1.54f
                val step=u*edge*(7+(i*17+layer*11)%12)/4.4f
                drawRect(x-step*.55f,floor-step*10,x+step*.55f,floor+1,ink)
                for(bough in 1..4) {
                    val y=floor-(10f-bough*2)*step
                    val radius=step*(.5f+.7f*bough)
                    drawRect(x-radius,y,x+radius,y+step*1.6f,ink)
                }
            }
        }
        ink.color=0xff18172e.toInt()
        drawRect(0f,ground,w,h,ink)
        ink.color=0xff5a486a.toInt()
        drawRect(w/2-13*pixel,ground,w/2+13*pixel,ground+2*u,ink)
        ink.color=0xff463452.toInt()
        drawRect(w/2-10*pixel,ground+2*u,w/2+10*pixel,ground+4*u,ink)
        restore()
    }
    override fun draw(canvas:Canvas)=with(canvas) {
        if(w<12 || h<12 || opacity==0)return@with
        val savePoint=save()
        translate(bounds.left.toFloat(),bounds.top.toFloat())
        scale(this@VesperSurface.density,this@VesperSurface.density)
        if(isAutoMirrored)scale(-1f,1f,w*.5f,0f)
        if(opacity!=255)saveLayerAlpha(0f,0f,w,h,opacity)
        val framed=kind==Kind.FRAME
        val gold=0xffffd49a.toInt()
        val hot=enabled && (lit||down)
        val edge=when {
            hot -> 0xffa7ffeb.toInt()
            kind==Kind.CURRENT -> 0xff70bfba.toInt()
            !enabled -> 0xff66566f.toInt()
            framed || kind==Kind.ACTION || kind==Kind.DECK -> gold
            kind==Kind.PAGE -> 0xff514460.toInt()
            kind==Kind.INK -> 0xff917fa0.toInt()
            kind==Kind.MENU -> 0xffd3b190.toInt()
            else -> 0xffad8dad.toInt()
        }
        val radius=if(framed)11f else 5f
        cut(1.5f,radius)
        // The last mark may be a translucent bevel on compact controls.
        // Never carry its alpha into the next wash after a resize.
        ink.alpha=255
        ink.shader=wash
        drawPath(outline,ink)
        ink.shader=null
        if(kind==Kind.PORTRAIT) {
            gloaming()
            cut(1.5f,radius)
        }
        stroke(edge,if(hot || chosen)2.4f else if(framed || kind==Kind.ACTION)1.6f else 1f)
        if(framed)frontispiece()
        else if(kind==Kind.PICKER) {
            ink.color=gold
            for(i in 0..3)drawRect(w-21+i*1.5f,h/2-3+i*2,w-10-i*1.5f,h/2-1+i*2,ink)
        } else if(kind==Kind.ACTION || kind==Kind.MENU || kind==Kind.KEY || kind==Kind.DECK) {
            ink.color=0x35fff0c2
            drawRect(9f,4f,w-9f,5f,ink)
            ink.color=0x6611091e
            drawRect(9f,h-6f,w-9f,h-4f,ink)
            if(kind==Kind.DECK && w>=32f && h>=32f) {
                gem(5f,h/2,1.2f,edge)
                gem(w-5f,h/2,1.2f,edge)
            } else if(kind==Kind.MENU || (kind==Kind.ACTION && w>126f)) {
                gem(6f,h/2,1.8f,edge)
                gem(w-6f,h/2,1.8f,edge)
            }
        }
        restoreToCount(savePoint)
    }
    override fun setAlpha(alpha:Int) { opacity=alpha; invalidateSelf() }
    override fun getAlpha()=opacity
    override fun setColorFilter(filter:ColorFilter?) { ink.colorFilter=filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity()=PixelFormat.TRANSLUCENT
}
