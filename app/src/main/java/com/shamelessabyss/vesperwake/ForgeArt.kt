// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import kotlin.math.*

/** A quiet continuation of the lanternfen title. Only this layer wakes
 * for the drifting lights. Stop even the slow cadence while unfocused. */
internal class ForgeFirmament(context:Context,private val motion:Boolean):View(context) {
    private val mural=BitmapFactory.decodeResource(resources,R.drawable.lanternfen_moonrise,
        BitmapFactory.Options().apply { inSampleSize=2;inScaled=false })
    private val d=resources.displayMetrics.density
    private val art=Paint(Paint.FILTER_BITMAP_FLAG)
    private val shade=Paint()
    private val lamp=Paint()
    private val bounds=RectF()

    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        if(w<=0 || h<=0)return
        mural?.let {
            val scale=max(w.toFloat()/it.width,h.toFloat()/it.height)
            val x=(w-it.width*scale)*.76f
            val y=(h-it.height*scale)*.33f
            bounds.set(x,y,x+it.width*scale,y+it.height*scale)
        }
        shade.shader=LinearGradient(0f,0f,0f,h.toFloat(),
            intArrayOf(0xab0b0b24.toInt(),0x80100b27.toInt(),0xc208061b.toInt()),
            null,Shader.TileMode.CLAMP)
    }

    override fun onWindowFocusChanged(hasWindowFocus:Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if(hasWindowFocus)invalidate()
    }

    override fun onDraw(c:Canvas) {
        c.drawColor(0xff1b1839.toInt())
        mural?.let { c.drawBitmap(it,null,bounds,art) }
        c.drawRect(0f,0f,width.toFloat(),height.toFloat(),shade)
        val animated=motion && isShown && hasWindowFocus()
        val t=if(animated)SystemClock.uptimeMillis()%36000L/36000f else 0f
        for(i in 0..27) {
            val phase=(t+i*.137f)%1f
            val x=width*((i*37)%101)/101f+sin((phase*6.283f+i))*6*d
            val y=(1f-phase)*height
            lamp.color=if(i%3==0)0xff86d7ee.toInt() else 0xffffda96.toInt()
            lamp.alpha=(160*sin(phase*3.14159f)).toInt().coerceIn(0,160)
            c.drawRect(x-d,y-d,x+d,y+d,lamp)
            if(i%4==0) {
                c.drawRect(x-.4f*d,y-3*d,x+.4f*d,y+3*d,lamp)
                c.drawRect(x-2*d,y-.4f*d,x+2*d,y+.4f*d,lamp)
            }
        }
        if(animated)postInvalidateDelayed(72L)
    }
}

/** Cut enamel, inset edge and corner filigree. Uses real Android states
 * for press, focus, checked and disabled, including keyboard navigation. */
internal class ForgeFrame(private val d:Float,private val primary:Boolean=false):Drawable() {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim=Path()
    private var strong=false
    private var down=false
    private var disabled=false
    override fun isStateful()=true
    override fun onStateChange(state:IntArray):Boolean {
        strong=state.contains(android.R.attr.state_selected) || state.contains(android.R.attr.state_checked)
        down=state.contains(android.R.attr.state_pressed) || state.contains(android.R.attr.state_focused)
        disabled=state.isNotEmpty() && !state.contains(android.R.attr.state_enabled)
        invalidateSelf()
        return true
    }
    override fun onBoundsChange(b:Rect) {
        val l=b.left+d;val r=b.right-d;val t=b.top+d;val bot=b.bottom-d
        val n=5*d
        rim.rewind()
        rim.moveTo(l+n,t);rim.lineTo(r-n,t);rim.lineTo(r,t+n);rim.lineTo(r,bot-n)
        rim.lineTo(r-n,bot);rim.lineTo(l+n,bot);rim.lineTo(l,bot-n);rim.lineTo(l,t+n);rim.close()
    }
    override fun draw(c:Canvas) {
        val active=strong || primary
        val line=when {
            disabled -> 0xff72637e.toInt()
            down -> 0xffffefd6.toInt()
            active -> 0xffffce79.toInt()
            else -> 0xff856c98.toInt()
        }
        ink.style=Paint.Style.FILL
        ink.color=when {
            disabled -> 0xdf21192b.toInt()
            down -> 0xff564366.toInt()
            primary -> 0xff493058.toInt()
            strong -> 0xf5234053.toInt()
            else -> 0xe317142f.toInt()
        }
        c.drawPath(rim,ink)
        ink.style=Paint.Style.STROKE
        ink.strokeWidth=if(active || down)1.45f*d else .9f*d
        ink.color=line
        c.drawPath(rim,ink)
        if(active || down) {
            val l=bounds.left+8*d;val r=bounds.right-8*d
            ink.strokeWidth=d
            for(i in 0..1){
                val y=if(i==0)bounds.top+4*d else bounds.bottom-4*d
                c.drawLine(l,y,l+8*d,y,ink)
                c.drawLine(r,y,r-8*d,y,ink)
            }
        }
    }
    override fun setAlpha(alpha:Int) { ink.alpha=alpha }
    override fun setColorFilter(filter:ColorFilter?) { ink.colorFilter=filter }
    @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
}

/** Hand-painted menu miniatures. These are illustrations for the cards,
 * independent of the actual seed sample in ForgeVista. */
internal class ForgeArt {
    private val thumbnails=mutableMapOf<Int,Bitmap>()
    fun scene(style:Int)=thumbnails.getOrPut(style){ paint(style) }

    private fun paint(id:Int):Bitmap {
        val bitmap=Bitmap.createBitmap(80,52,Bitmap.Config.ARGB_8888)
        val c=Canvas(bitmap)
        val p=Paint()
        fun stroke(x:Int,y:Int,w:Int,h:Int,tone:Int) {
            p.color=tone or 0xff000000.toInt()
            c.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),p)
        }
        fun disc(x:Int,y:Int,r:Int,tone:Int) {
            for(dy in -r..r){
                val dx=sqrt((r*r-dy*dy).toDouble()).toInt()
                stroke(x-dx,y+dy,2*dx+1,1,tone)
            }
        }
        fun range(x:Int,y:Int,slope:Int,back:Int,front:Int,snow:Int=0){
            for(dy in 0..(40-y).coerceAtLeast(0)) {
                val w=dy*slope/8
                stroke(x-w,y+dy,w+1,1,if(dy<3 || snow>0 && dy<snow-(dy%3))0xeadcec else front)
                stroke(x+1,y+dy,w,1,back)
            }
        }
        fun pine(x:Int,y:Int,h:Int,crown:Int=0x173449) {
            stroke(x,y-h,1,h,0x1c1935)
            for(i in 0..2){
                val r=max(1,h/7+i-1)
                for(j in 0..r*2) {
                    val w=j/2
                    stroke(x-w,y-h+i*h/5+j,w*2+1,1,crown)
                    if(j%3==0)stroke(x-w,y-h+i*h/5+j,1,1,0x6ab7a2)
                }
            }
        }
        fun isle(x:Int,y:Int,r:Int,sky:Boolean=false) {
            for(dy in 0..r){
                val w=max(0,r-dy-(dy%2))
                stroke(x-w,y+dy,2*w+1,1,if(dy==0)0xbcdc92 else if(dy<3)0x52868e else 0x28213e)
            }
            pine(x-2,y,r+3)
            pine(x+2,y,r)
            if(sky){
                stroke(x+4,y+2,2,r+5,0x85d2e3)
                stroke(x+4,y+4,1,r+1,0xe2f2fc)
            }
        }
        val dawn=id in listOf(0,2,7,10,12,14)
        val cold=id==4 || id==8
        val top=if(cold)0x153049 else if(dawn)0x452851 else 0x231b4a
        val bottom=if(cold)0x89cadd else if(dawn)0xeb996a else 0xa17ed3
        p.shader=LinearGradient(0f,0f,0f,40f,top or 0xff000000.toInt(),bottom or 0xff000000.toInt(),Shader.TileMode.CLAMP)
        c.drawRect(0f,0f,80f,52f,p)
        p.shader=null
        for(i in 1..23)stroke(i*29%80,i*19%22,if(i%7==0)2 else 1,1,0xf5dcdb)
        disc(if(id==4)20 else 58,15,7,if(cold)0xd7f8ff else 0xffda98)
        stroke(50,17,14,1,0xeead9b)
        stroke(57,19,17,1,0xdf9c99)
        range(10,19,11,0x49395f,0x816698)
        range(35,15,11,0x473a65,0x806292)
        range(68,22,13,0x443458,0x885988)
        stroke(0,34,80,18,0x304766)
        for(i in 0..34)stroke(47+(i*3%21),34+i*5%18,1+i%4,1,if(i%3==0)0xe4b4b8 else 0x8b879c)
        when(id) {
            3 -> { isle(11,34,11);isle(40,35,7);isle(69,38,9);isle(26,42,9) }
            6 -> { isle(16,17,10,true);isle(42,26,8,true);isle(69,31,6,true) }
            5,13,14 -> {
                for(i in 0..79){
                    stroke(i,0,1,6+abs(34-i)/4+(i*3%7),0x271534)
                    stroke(i,42-abs(45-i)/4,1,25,0x1b1633)
                }
                for(i in 0..5){
                    val x=7+i*5;val h=7+i*11%18
                    for(j in 0 until h){
                        val dx=if(i%2==0)j/4 else -j/4
                        stroke(x+dx,44-j,4,1,0x592a84)
                        stroke(x+dx,44-j,2,1,0x96ebec)
                    }
                }
            }
            1 -> {
                stroke(0,24,32,24,0x243550);stroke(0,24,32,2,0x619f93)
                for(i in 0..8)stroke(9+i,25,1,20+i%3,if(i%3==0)0xd3fff7 else 0x5bbfce)
                for(i in 0..8)stroke(4+3*i,44+i%3,5,1,0xc4f3e5)
                pine(25,24,16);pine(6,24,20)
            }
            4,8 -> {
                range(44,4,8,0x334366,0x6882a8,9)
                range(19,16,10,0x28415d,0x607692,7)
                stroke(0,40,80,12,0xd9e4ed)
                for(x in 3..76 step 7)pine(x,43,if(id==8)5 else 8+x%9)
            }
            2 -> {
                range(15,7,6,0x34263f,0x6c344b)
                range(42,22,7,0x34263f,0x633451)
                stroke(0,39,80,13,0x391f38)
                for(i in 0..12)stroke(22+i/2,39+i,3,1,0xffad55)
                for(i in 0..12)stroke(23-i/2,39+i,1,1,0xe84b38)
            }
            7 -> {
                stroke(8,20,17,25,0x463252);stroke(6,18,21,3,0xbd8a60)
                for(i in 0..2)stroke(9+6*i,14,4,5,0x553556)
                stroke(15,25,3,7,0xffca6d);stroke(3,43,38,9,0x1f2f43)
                pine(31,43,19);pine(5,43,15)
            }
            else -> {
                for(i in 0..47)stroke(i,30+i/4,1,26,if(i%3==0)0x244655 else 0x1c3249)
                for(i in 0..6)pine(4+6*i,32+6*i/4,7+(i*3)%16)
                for(i in 0..17)stroke(75-i,39+i/2,7,1,0x173549)
            }
        }
        if(id==13 || id==14){
            val sx=BlightSheet.left(true,0)-BlightSheet.X
            val sy=BlightSheet.top(id-12)-BlightSheet.Y
            val crystal=Bitmap.createBitmap(BlightSheet.pixels,sy*BlightSheet.WIDTH+sx,
                BlightSheet.WIDTH,BlightSheet.W,BlightSheet.H,Bitmap.Config.ARGB_8888)
            c.drawBitmap(crystal,null,Rect(19,4,67,48),p)
        }
        if(id==8)for(i in 0..32)stroke(i*27%80,i*17%52,1,1,0xd7f7ff)
        stroke(0,50,80,2,0x181328)
        return bitmap
    }
}

/** Seven increasingly large globes paired with exact tile dimensions. */
internal class ForgeScale(private val index:Int):Drawable() {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(c:Canvas) {
        val keep=c.save()
        c.translate(bounds.exactCenterX(),bounds.exactCenterY())
        val unit=min(bounds.width(),bounds.height())/48f
        c.scale(unit,unit)
        val r=6f+index*2.4f
        p.color=0xff165363.toInt()
        p.style=Paint.Style.FILL
        c.drawCircle(0f,-3f,r,p)
        p.style=Paint.Style.STROKE
        p.strokeWidth=1.2f
        p.color=FieldworkSkin.seaGlass
        c.drawOval(-r*.46f,-3-r,r*.46f,-3+r,p)
        c.drawLine(-r,-3f,r,-3f,p)
        p.color=FieldworkSkin.amber
        c.drawCircle(0f,-3f,r,p)
        c.rotate(-22f,0f,-3f)
        c.drawOval(-r-6,-6f,r+6,0f,p)
        c.rotate(22f,0f,-3f)
        p.style=Paint.Style.FILL
        for(i in 0..6) {
            p.color=if(i<=index)FieldworkSkin.amber else 0xff69547e.toInt()
            c.drawRect(i*6-20f,20f,i*6-16f,23f,p)
        }
        c.restoreToCount(keep)
    }
    override fun setAlpha(alpha:Int){ p.alpha=alpha }
    override fun setColorFilter(filter:ColorFilter?){ p.colorFilter=filter }
    @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
}

/** Cast die for reroll, layered parchment for copying the exact seed. */
internal class ForgeSeedMark(private val roll:Boolean):Drawable() {
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin=Paint.Join.ROUND
        strokeWidth=1.6f
    }
    override fun draw(c:Canvas) {
        val saved=c.save()
        c.translate(bounds.exactCenterX(),bounds.exactCenterY())
        c.scale(bounds.width()/24f,bounds.height()/24f)
        pen.color=FieldworkSkin.amber
        pen.style=Paint.Style.STROKE
        if(roll){
            c.rotate(22f)
            c.drawRoundRect(-8f,-8f,8f,8f,2f,2f,pen)
            pen.color=FieldworkSkin.seaGlass
            pen.style=Paint.Style.FILL
            c.drawCircle(0f,0f,1.65f,pen)
            for(i in -1..1 step 2)for(j in -1..1 step 2)c.drawCircle(i*4.7f,j*4.7f,1.35f,pen)
        } else {
            c.drawRoundRect(-8f,-5f,4f,10f,1.5f,1.5f,pen)
            c.drawLine(-4f,-9f,8f,-9f,pen)
            c.drawLine(8f,-9f,8f,6f,pen)
            pen.color=FieldworkSkin.seaGlass
            for(y in -1..5 step 3)c.drawLine(-5f,y.toFloat(),1f,y.toFloat(),pen)
        }
        c.restoreToCount(saved)
    }
    override fun setAlpha(alpha:Int){pen.alpha=alpha}
    override fun setColorFilter(filter:ColorFilter?){pen.colorFilter=filter}
    @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
}

/** Draw the selection synchronously, including with animations disabled. */
internal class ForgeCheck(private val d:Float):Drawable() {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin=Paint.Join.ROUND
        strokeCap=Paint.Cap.ROUND
    }
    private var tick=false
    private var active=true
    override fun getIntrinsicWidth()=(33*d).toInt()
    override fun getIntrinsicHeight()=(26*d).toInt()
    override fun isStateful()=true
    override fun onStateChange(state:IntArray):Boolean {
        tick=state.contains(android.R.attr.state_checked)
        active=state.contains(android.R.attr.state_enabled)
        invalidateSelf()
        return true
    }
    override fun draw(c:Canvas) {
        val saved=c.save()
        c.translate(bounds.left+20*d,bounds.exactCenterY())
        c.scale(d,d)
        ink.style=Paint.Style.STROKE
        ink.strokeWidth=1.6f
        ink.color=if(!active)0xff877797.toInt() else if(tick)FieldworkSkin.amber else FieldworkSkin.seaGlass
        c.drawRoundRect(-9f,-9f,9f,9f,2f,2f,ink)
        if(tick) {
            ink.strokeWidth=2.7f
            c.drawLine(-5f,0f,-1.5f,4f,ink)
            c.drawLine(-1.5f,4f,5f,-4f,ink)
        }
        c.restoreToCount(saved)
    }
    override fun setAlpha(alpha:Int){ ink.alpha=alpha }
    override fun setColorFilter(filter:ColorFilter?){ ink.colorFilter=filter }
    @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
}
