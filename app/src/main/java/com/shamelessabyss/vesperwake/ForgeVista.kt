// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** A decorative copy of the selected landscape behind generation progress. */
internal class ForgeBackdrop(context:Context):ForgeVista(context,true)

/** A bounded, read-only illustration of an immutable Forge preview. */
internal open class ForgeVista(context:Context,private val backdrop:Boolean=false):LinearLayout(context) {
    private companion object {
        val painter=ThreadPoolExecutor(0,1,20,TimeUnit.SECONDS,LinkedBlockingQueue()) { r ->
            Thread(r,"Forge illustration").apply { isDaemon=true }
        }
    }
    private class Frame(val art:ForgeVistaArt,val pixels:Bitmap)
    private val labels=VistaLayer.values()
    private val main=Handler(Looper.getMainLooper())
    private val scene=Scene()
    private val caption=TextView(context).apply {
        textSize=14f
        gravity=Gravity.CENTER
        setTextColor(FieldworkSkin.body)
        setPadding(dp(5),dp(5),dp(5),dp(3))
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val strip=if(backdrop)null else LayerStrip()
    private var sample:ForgePreview?=null
    private var selected=VistaLayer.SURFACE
    private var cursor=-1
    private var animate=false
    private val cache=LinkedHashMap<VistaLayer,Frame>()
    private var frame:Frame?=null
    private var work:Runnable?=null
    private var ticket=0
    private fun dp(v:Int)=(resources.displayMetrics.density*v).roundToInt()
    init {
        orientation=VERTICAL
        addView(scene,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        if(strip!=null) {
            addView(caption,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
            addView(strip,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        } else {
            importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        loading()
    }

    fun loading()=clear("Reading the landscape…")
    fun unavailable()=clear("Landscape preview unavailable")
    private fun clear(message:String) {
        cancel()
        sample=null
        cursor=-1
        cache.clear()
        frame=null
        caption.text=message
        strip?.refresh()
        scene.contentDescription=message
        scene.isClickable=false
        scene.isFocusable=false
        scene.invalidate()
    }
    val point get()=VistaPoint(selected,cursor)
    fun show(sample:ForgePreview,animate:Boolean,restore:VistaPoint?=null) {
        if(sample.columns.isEmpty())return unavailable()
        if(this.sample!==sample) {
            cache.clear()
            cursor=-1
        }
        if(restore!=null) {
            selected=restore.layer
            cursor=restore.index.takeIf { it in sample.columns.indices } ?: -1
        }
        this.sample=sample
        this.animate=animate && ValueAnimator.areAnimatorsEnabled()
        strip?.refresh()
        refresh()
    }

    private fun describe() {
        val map=sample ?: return
        val art=frame?.art ?: return
        val columns=map.columns
        val c=columns.getOrNull(cursor)
        val words=if(c==null) {
            when(selected) {
                VistaLayer.SURFACE -> {
                    val water=100*columns.count { it.water<it.surface }/columns.size
                    "${columns.map { it.habitat }.distinct().size} biomes  ·  ≈$water% water  ·  Tap to inspect"
                }
                VistaLayer.BIOMES -> "The ribbon follows each region. Tap a colour to identify it."
                VistaLayer.DEPTHS -> "Dark pockets show sampled openings at 16 depths."
                VistaLayer.CLIMATE -> "Upper ribbon shows warmth, lower ribbon shows moisture."
            }
        } else {
            val detail=when(selected) {
                VistaLayer.SURFACE -> {
                    val shore=if(c.water==c.surface)"Dry" else "${c.surface-c.water} tiles of water"
                    "Row ${c.surface}  ·  $shore"+if(c.sky>=0)"  ·  Sky island" else ""
                }
                VistaLayer.BIOMES -> "${c.canopy} of 5 nearby columns support trees"
                VistaLayer.DEPTHS -> "${Integer.bitCount(c.caves and 65535)} of 16 depths open"
                VistaLayer.CLIMATE -> "Warmth ${100*c.heat/4095}%  ·  Moisture ${100*c.moisture/4095}%"
            }
            "${art.region(cursor)}  ·  $detail"
        }
        caption.text=words
        scene.contentDescription="${selected.label} preview. $words. " +
            if(c==null)"Select a sample." else "Sample ${cursor+1} of ${columns.size}. Select again for overview."
        scene.invalidate()
    }

    private fun cancel() {
        ++ticket
        work?.let { painter.remove(it) }
        work=null
    }
    private fun display(next:Frame) {
        frame=next
        if(backdrop) {
            scene.invalidate()
            return
        }
        scene.isClickable=true
        scene.isFocusable=true
        describe()
    }
    private fun refresh() {
        cancel()
        val map=sample ?: return
        if(scene.width<=0 || scene.height<=0 || !isAttachedToWindow)return
        val w=if(scene.width<dp(460))320 else 480
        val h=(w*scene.height/scene.width).coerceIn(96,240)
        val layer=selected
        val saved=cache[layer]
        if(saved!=null && saved.art.width==w && saved.art.height==h) {
            display(saved)
            return
        }
        frame=null
        scene.invalidate()
        scene.isClickable=false
        scene.contentDescription="Drawing ${layer.label}"
        caption.text=scene.contentDescription
        val current=ticket
        // Keep at most one queued illustration for this view. An older
        // render finishing during a seed change can never replace the new one.
        val job=Runnable {
            val art=ForgeVistaArt(map,layer,w,h)
            val next=Frame(art,Bitmap.createBitmap(art.draw(),w,h,Bitmap.Config.ARGB_8888))
            main.post {
                if(current==ticket) {
                    work=null
                    if(cache.size>=2)cache.remove(cache.keys.first())
                    cache[layer]=next
                    display(next)
                }
            }
        }
        work=job
        painter.execute(job)
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refresh()
    }
    override fun onDetachedFromWindow() {
        cancel()
        cache.clear()
        frame=null
        super.onDetachedFromWindow()
    }

    private inner class Scene:View(context) {
        private val brush=Paint().apply { isFilterBitmap=false }
        private val bounds=Rect()
        private val visible=Rect()
        private var tapped=-1
        init {
            setBackgroundColor(0xff19142c.toInt())
            if(!backdrop)setOnClickListener {
                val n=sample?.columns?.size ?: return@setOnClickListener
                cursor=when {
                    tapped>=0 && tapped!=cursor -> tapped
                    cursor>=0 -> -1
                    else -> n/2
                }
                describe()
            }
        }
        override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
            val w=MeasureSpec.getSize(widthMeasureSpec)
            val h=if(backdrop)(w*32/100).coerceIn(dp(92),dp(152))
                  else (w*42/100).coerceIn(dp(132),dp(232))
            setMeasuredDimension(w,resolveSize(h,heightMeasureSpec))
        }
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
            bounds.set(0,0,w,h)
            refresh()
        }
        override fun performClick():Boolean {
            val handled=super.performClick()
            tapped=-1
            return handled
        }
        override fun onTouchEvent(event:MotionEvent):Boolean {
            if(event.actionMasked==MotionEvent.ACTION_UP && width>0) {
                val n=sample?.columns?.size ?: return false
                tapped=(event.x*n/width).toInt().coerceIn(0,n-1)
            }
            if(event.actionMasked==MotionEvent.ACTION_CANCEL)tapped=-1
            return super.onTouchEvent(event)
        }
        private fun inspect(delta:Int):Boolean {
            val n=sample?.columns?.size ?: return false
            if(backdrop || frame==null)return false
            val next=if(cursor<0)n/2 else (cursor+delta).coerceIn(0,n-1)
            if(next==cursor)return false
            cursor=next
            describe()
            return true
        }
        override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            if(backdrop || frame==null)return
            info.isScrollable=true
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
        override fun performAccessibilityAction(action:Int,arguments:Bundle?):Boolean = when(action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> inspect(1)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> inspect(-1)
            else -> super.performAccessibilityAction(action,arguments)
        }
        override fun onKeyDown(keyCode:Int,event:KeyEvent):Boolean {
            if(keyCode==KeyEvent.KEYCODE_DPAD_LEFT && inspect(-1))return true
            if(keyCode==KeyEvent.KEYCODE_DPAD_RIGHT && inspect(1))return true
            return super.onKeyDown(keyCode,event)
        }
        override fun onDraw(canvas:Canvas) {
            val pic=frame
            val unit=resources.displayMetrics.density
            val gold=FieldworkSkin.amber
            fun bar(x:Float,y:Float,w:Float,h:Float,color:Int) {
                brush.color=color
                canvas.drawRect(x,y,x+w,y+h,brush)
            }
            fun gem(x:Float,y:Float,r:Float,tint:Int) {
                bar(x-r,y-unit*.5f,2*r,unit,tint)
                bar(x-unit*.5f,y-r,unit,2*r,tint)
                bar(x-r*.27f,y-r*.27f,r*.54f,r*.54f,tint)
            }
            if(pic==null) {
                gem(width*.5f,height*.5f,unit*12,gold)
                for(d in -3..3)if(d!=0)gem(width*.5f+d*unit*21,height*.5f,unit*(5-abs(d)),FieldworkSkin.lilac)
            } else {
                brush.color=-1
                canvas.drawBitmap(pic.pixels,null,bounds,brush)
                if(animate && isShown && windowVisibility==VISIBLE && getLocalVisibleRect(visible)) {
                    val time=(SystemClock.uptimeMillis()/95%512).toInt()
                    for(i in 0..8) {
                        val phase=abs((time+i*27)%64-32)
                        val x=width*(i*137%89+6)/100f
                        val y=height*(i*13%12+4)/100f
                        gem(x,y,unit*(1f+phase*.074f),(gold and 0xffffff) or ((phase*6) shl 24))
                    }
                    for(i in 0..2) {
                        val x=((time+179*i)%512)*(width+44*unit)/512f-44*unit
                        val y=height*(9+4*i)/100f
                        bar(x,y,unit*32,unit,0x30ffe9dd)
                        bar(x+unit*10,y-unit,unit*12,unit,0x26ffdec0)
                        bar(x+unit*36,y,unit*5,unit,0x33ffc6d0)
                    }
                    postInvalidateDelayed(95)
                }
                if(cursor>=0) {
                    val x=width*pic.art.x(cursor)/pic.art.width.toFloat()
                    val y=height*pic.art.water(cursor)/pic.art.height.toFloat()
                    bar(x-unit*1.5f,0f,unit*3,height.toFloat(),0x77201639)
                    bar(x-unit*.5f,0f,unit,height.toFloat(),gold)
                    gem(x,y,unit*7,0xff271631.toInt())
                    gem(x,y,unit*5,gold)
                }
            }
            val edge=if(isFocused)gold else 0xff957297.toInt()
            for(j in 0..1) {
                val y=j*(height-unit)
                bar(0f,y,width.toFloat(),unit,edge)
                for(k in 0..1) {
                    bar(k*(width-unit),0f,unit,height.toFloat(),edge)
                    bar(k*(width-12*unit),y,12*unit,unit,gold)
                    bar(k*(width-unit),j*(height-12*unit),unit,12*unit,gold)
                    gem(unit*5+k*(width-10*unit),unit*5+j*(height-10*unit),unit*3,gold)
                }
            }
        }
    }

    /** Reflow whole controls on a narrow Fold cover or at large text sizes. */
    private inner class LayerStrip:ViewGroup(context) {
        private var across=4
        private var rowHeight=0
        init {
            for(layer in labels) {
                val button=Button(context)
                button.isAllCaps=false
                button.textSize=14f
                button.typeface=Typeface.create(Typeface.SERIF,Typeface.BOLD)
                button.text=layer.label
                button.minHeight=dp(48)
                button.minWidth=dp(48)
                button.setSingleLine(false)
                button.ellipsize=null
                button.setOnClickListener {
                    if(selected!=layer) {
                        selected=layer
                        refresh()
                        this@ForgeVista.refresh()
                    }
                }
                addView(button)
            }
        }
        fun refresh() {
            for(i in labels.indices) {
                val b=getChildAt(i) as Button
                b.isEnabled=sample!=null
                b.isSelected=labels[i]==selected
                FieldworkSkin.page(b,b.isSelected)
                b.setTextColor(if(!b.isEnabled)FieldworkSkin.dim else if(b.isSelected)FieldworkSkin.amber else FieldworkSkin.title)
                b.setPadding(dp(4),dp(5),dp(4),dp(5))
            }
        }
        override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
            val w=MeasureSpec.getSize(widthMeasureSpec)
            val need=labels.indices.maxOf { i ->
                (getChildAt(i) as Button).paint.measureText(labels[i].label).roundToInt()+dp(16)
            }.coerceAtLeast(dp(48))
            across=if(w>=4*need)4 else if(w>=2*need)2 else 1
            rowHeight=dp(48)
            for(i in labels.indices) {
                val btn=getChildAt(i)
                btn.measure(MeasureSpec.makeMeasureSpec(w/across,MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED))
                rowHeight=maxOf(rowHeight,btn.measuredHeight)
            }
            setMeasuredDimension(w,resolveSize(rowHeight*(4/across),heightMeasureSpec))
        }
        override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int) {
            for(i in labels.indices) {
                val x=i%across
                val y=(i/across)*rowHeight
                getChildAt(i).layout(x*width/across,y,(x+1)*width/across,y+rowHeight)
            }
        }
    }
}
