// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Bitmap
import com.shamelessabyss.vesperwake.core.PrismaAtlas
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import com.shamelessabyss.vesperwake.core.SurveyorAnimation

// The compact badge already represents the weapon and empty quiver.
// Don't paint a second full-length weapon or its ammunition across the face.
private val carriedGear=listOf(WornSlot.HAND,WornSlot.AMMO,WornSlot.SHIELD)
    .fold(0) { mask,slot -> slot.patterns.fold(mask) { bits,id -> bits or (1 shl (id-1)) } }
internal fun compactPortraitMask(worn:Int)=worn and carriedGear.inv()

internal class HeroPreview(context:Context,private val base:Bitmap?,private val still:Boolean=false):View(context) {
    private val paint=Paint().apply { isFilterBitmap=false }
    private val src=Rect()
    private val dst=Rect()
    private var sheet:Bitmap?=null
    private var equipped:Bitmap?=null
    private var held:android.graphics.drawable.Drawable?=null
    private val icons by lazy(LazyThreadSafetyMode.NONE) { NightPackIcons(resources) }
    private var displayKey=Int.MIN_VALUE
    private var headshot=false
    private var emptyBow=false
    private var title=""
    private val motion=!still && runCatching {
        Settings.Global.getFloat(context.contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0
    }.getOrDefault(false)
    var running=false
        set(value) { field=value; invalidate() }
    init {
        background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xff191932.toInt(),0xff372955.toInt(),0xff1a1427.toInt())).apply {
            cornerRadius=12f*resources.displayMetrics.density
        }
    }
    fun show(hero:HeroIdentity?) {
        title=hero?.name?.ifBlank { "New Hero" } ?: "Saltglass Surveyor"
        contentDescription=title
        displayKey=Int.MIN_VALUE
        headshot=false
        equipped=null
        held=null
        sheet=base?.let { HeroAtlas.dress(it,hero,still) }
        invalidate()
    }

    /** One update per equipment change, never one bitmap per render. */
    fun showKit(panel:RootsPanel?,compact:Boolean=false) {
        val dead=panel?.dead==true
        val worn=if(dead) 0 else (panel?.worn ?: 0)
        drawOutfit(worn,dead,compact)
    }

    /** Only for a local comparison portrait. Never synthesize a field page. */
    fun showFitting(look:PackLook) = drawOutfit(look.art,false,false)

    private fun drawOutfit(worn:Int,dead:Boolean,compact:Boolean) {
        if(!still) return
        val key=if(dead) -1 else worn
        if(key==displayKey && compact==headshot) return
        val baseFrame=sheet ?: return
        displayKey=key
        headshot=compact
        val name=if(dead) "Recovery" else NightPortrait.description(worn)
        contentDescription="Equipment · $title"+if(name.isEmpty()) "" else " · $name"
        val hand=NightPortrait.hand(worn)
        held=if(compact && hand>0) icons.badge(hand,16) else null
        emptyBow=NightPortrait.emptyBow(worn)
        equipped=if(worn!=0 || compact) {
            val p=IntArray(NightPortrait.WIDTH*NightPortrait.HEIGHT)
            val r=PrismaAtlas.surveyor(0)
            val full=baseFrame.width!=r.width
            baseFrame.getPixels(p,(NightPortrait.Y-24)*NightPortrait.WIDTH+NightPortrait.X-16,
                NightPortrait.WIDTH,if(full) r.left else 0,if(full) r.top else 0,32,48)
            NightPortrait.compose(p,if(compact)compactPortraitMask(worn) else worn)
            Bitmap.createBitmap(p,NightPortrait.WIDTH,NightPortrait.HEIGHT,Bitmap.Config.ARGB_8888)
        } else null
        invalidate()
    }

    private fun drawKit(c:Canvas,b:Bitmap) {
        if(headshot) src.set(NightPortrait.X-15,NightPortrait.Y-24,NightPortrait.X+15,NightPortrait.Y+6)
        else src.set(0,0,b.width,b.height)
        val scale=minOf(width.toFloat()/src.width(),height.toFloat()/src.height())
        val dx=(src.width()*scale*.5f).toInt()
        val dy=(src.height()*scale*.5f).toInt()
        dst.set(width/2-dx,height/2-dy,width/2+dx,height/2+dy)
        c.drawBitmap(b,src,dst,paint)
        val badge=held ?: return
        val size=minOf(width,height)*.44f
        val cx=width-size*.55f
        val cy=height-size*.55f
        paint.color=if(emptyBow)0xffff8a79.toInt() else 0xffd8b776.toInt()
        c.drawCircle(cx,cy,size*.54f,paint)
        paint.color=0xff211933.toInt()
        c.drawCircle(cx,cy,size*.46f,paint)
        val radius=size*.44f
        badge.setBounds((cx-radius).toInt(),(cy-radius).toInt(),(cx+radius).toInt(),(cy+radius).toInt())
        badge.draw(c)
        paint.color=Color.WHITE
    }

    override fun onDraw(c:Canvas) {
        equipped?.let { drawKit(c,it); return }
        val bitmap=sheet ?: return
        val frame=SurveyorAnimation.frame(SystemClock.uptimeMillis()*60/1000,running,false,false,motion)
        val r=PrismaAtlas.surveyor(frame)
        val size=minOf(width/36,height/52).coerceAtLeast(1)
        val x=width/2
        val y=height/2
        val d=resources.displayMetrics.density
        paint.color=0xff79648d.toInt()
        paint.style=Paint.Style.STROKE
        paint.strokeWidth=d
        c.drawCircle(x.toFloat(),y-4f*size,15f*size,paint)
        paint.color=0xffdeaf72.toInt()
        c.drawLine(x-12f*size,y+22f*size,x+12f*size,y+22f*size,paint)
        paint.style=Paint.Style.FILL
        paint.color=Color.WHITE
        if(still && bitmap.width==r.width) src.set(0,0,r.width,r.height)
        else src.set(r.left,r.top,r.left+r.width,r.top+r.height)
        dst.set(x-16*size,y-24*size,x+16*size,y+24*size)
        c.drawBitmap(bitmap,src,dst,paint)
        if(motion && isShown && hasWindowFocus()) postInvalidateDelayed(if(running) 50L else 150L)
    }
    override fun onWindowFocusChanged(hasWindowFocus:Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if(hasWindowFocus) invalidate()
    }
}
