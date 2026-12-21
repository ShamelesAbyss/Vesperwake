// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import kotlin.math.*

/** Paused map sheet. Exploration history belongs to the current Field.
 * All trailmark mutations go back through the existing Survey controls. */
internal class NightMap(private val owner:Activity, private val chart:NightChart) {
    var onSurvey:()->Unit={}
    var onManage:()->Unit={}
    var onMark:()->Unit={}

    private fun dp(v:Int)=(v*owner.resources.displayMetrics.density).roundToInt()
    private fun row()=LinearLayout(owner).apply { gravity=Gravity.CENTER_VERTICAL }
    private fun text(label:String,color:Int=FieldworkSkin.title)=TextView(owner).apply {
        text=label
        setTextColor(color)
        setSingleLine()
        textSize=14f
        setPadding(dp(5),dp(3),dp(5),dp(3))
    }
    private fun control(label:String,click:()->Unit)=Button(owner).apply {
        text=label
        contentDescription=label
        isAllCaps=false
        setSingleLine()
        textSize=14f
        FieldworkSkin.craftButton(this,false,menuTone=true)
        setTextColor(FieldworkSkin.title)
        minimumWidth=dp(48)
        minWidth=dp(48)
        minHeight=dp(48)
        setPadding(dp(10),dp(3),dp(10),dp(3))
        setOnClickListener { if(window.isShowing) click() }
    }
    private fun rail(view:View)=HorizontalScrollView(owner).apply {
        addView(view)
        isHorizontalScrollBarEnabled=true
    }
    // AlertController measures custom content as WRAP_CONTENT. With only
    // a weighted zero-height picture that collapses to just the toolbars.
    // Spend the available panel height, including on the first layout.
    private val root=object:LinearLayout(owner) {
        override fun onMeasure(widthSpec:Int,heightSpec:Int) {
            val size=MeasureSpec.getSize(heightSpec)
            val bound=if(size>0)size else owner.window.decorView.height.coerceAtLeast(dp(240))
            super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(bound,MeasureSpec.EXACTLY))
        }
    }.apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(6),dp(4),dp(6),dp(4))
        background=GradientDrawable().apply {
            setColor(0xf6141024.toInt())
            setStroke(dp(1),0xff987dac.toInt())
            cornerRadius=dp(12).toFloat()
        }
    }
    val window:AlertDialog=AlertDialog.Builder(owner,R.style.VesperFieldworkDialog).setView(root).create()
    private val title=text("Field map",FieldworkSkin.amber)
    private val info=text("",0xffb7e9e4.toInt())
    private val image=ImageView(owner).apply {
        scaleType=ImageView.ScaleType.FIT_XY
        setBackgroundColor(0xff110f23.toInt())
    }
    private var pixels:Bitmap?=null
    private var frame=NightChart.Viewport(chart.x,chart.y,.25f)
    private var overview=true
    private val spots=row()
    private val showMini=control("Minimap") {
        chart.miniEnabled=!chart.miniEnabled
        miniState()
    }

    init {
        window.setCanceledOnTouchOutside(true)
        // On a cover display the coordinates used to scroll off the
        // right edge behind Close. Give them their own narrow caption.
        val separateTitle=owner.resources.configuration.screenHeightDp>=420
        if(separateTitle)root.addView(rail(title))
        root.addView(row().apply {
            addView(rail(row().apply {
                addView(control("Overview"){ overview=true; draw() })
                addView(control("You"){ go(chart.x,chart.y) })
                addView(control("−"){ zoom(2f) }.apply { contentDescription="Zoom out" })
                addView(control("+"){ zoom(.5f) }.apply { contentDescription="Zoom in" })
                addView(showMini)
                if(!separateTitle)addView(title)
            }),LinearLayout.LayoutParams(0,-2,1f))
            addView(control("Close"){ window.dismiss() })
        })
        root.addView(image,LinearLayout.LayoutParams(-1,dp(64),1f))
        root.addView(rail(row().apply {
            addView(info)
            addView(text("✦ You",Color.WHITE))
            addView(text("Trail",0xffffc772.toInt()))
            addView(text("Water",0xff59bbef.toInt()))
            addView(text("Moss",0xff70d5aa.toInt()))
            addView(text("Rock",0xffb98c9e.toInt()))
            addView(text("Tap to center  ·  Drag to pan  ·  Session only"))
        }))
        root.addView(rail(row().apply {
            addView(control("Mark footing"){ onMark() })
            addView(control("Manage"){ onManage() })
            addView(control("Survey"){ onSurvey() })
            addView(spots)
        }))
        miniState()
        image.addOnLayoutChangeListener { _,l,t,r,b,l0,t0,r0,b0 ->
            if(r-l!=r0-l0 || b-t!=b0-t0) draw()
        }
        image.setOnClickListener { go(chart.x,chart.y) }
        var pressX=0f
        var pressY=0f
        var single=false
        image.setOnTouchListener { view,event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressX=event.x
                    pressY=event.y
                    single=true
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> single=false
                MotionEvent.ACTION_UP -> if(single) {
                    val raster=pixels ?: return@setOnTouchListener true
                    val dx=event.x-pressX; val dy=event.y-pressY
                    val drag=max(abs(dx),abs(dy))>dp(7)
                    val deltaX=if(drag) -dx else event.x-view.width*.5f
                    val deltaY=if(drag) -dy else event.y-view.height*.5f
                    val nx=frame.x+(deltaX*raster.width/view.width*frame.step).roundToInt()
                    val ny=frame.y+(deltaY*raster.height/view.height*frame.step).roundToInt()
                    pan(nx,ny)
                }
            }
            true
        }
    }

    private fun miniState() {
        showMini.text=if(chart.miniEnabled) "Minimap on" else "Minimap off"
        showMini.contentDescription=showMini.text
        showMini.isSelected=chart.miniEnabled
        showMini.setTextColor(if(chart.miniEnabled) FieldworkSkin.amber else FieldworkSkin.lilac)
    }

    fun place() {
        val w=window.window ?: return
        w.setDimAmount(.2f)
        w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w.setLayout(-1,-1)
        if(android.os.Build.VERSION.SDK_INT>=30 && ControlStore(owner).read().immersive) {
            w.insetsController?.let {
                it.systemBarsBehavior=android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(android.view.WindowInsets.Type.systemBars())
            }
        }
        root.minimumHeight=(owner.window.decorView.height*.85f).roundToInt()
        refresh()
        image.post { if(window.isShowing)draw() }
    }

    fun refresh() {
        title.text=if(chart.ready) "${chart.region}  ·  ${chart.x}, ${chart.y}"+
            (chart.depth?.let { "  ·  Depth $it" } ?: "") else "Waiting for first sighting"
        spots.removeAllViews()
        fun add(label:String,x:Int,y:Int,color:Int) {
            spots.addView(control("$label  $x, $y"){ go(x,y) }.apply { setTextColor(color) })
        }
        for(loc in chart.destinations) add(loc.label,loc.x,loc.y,if(loc.label=="Pack")
            0xffff8f92.toInt() else 0xffffd373.toInt())
        for(pin in chart.flags) add((if(chart.bearing==pin) "★ " else "")+"M${pin.id}",
            pin.x,pin.y,0xffd898ff.toInt())
        for(loc in chart.landmarks) add(loc.label,loc.x,loc.y,0xff8fead9.toInt())
        draw()
    }

    private fun pan(x:Int,y:Int) {
        frame=frame.copy(x=x.coerceIn(-1_000_096,1_000_096),y=y.coerceIn(-1024,1024))
        overview=false
        draw()
    }
    private fun go(x:Int,y:Int) {
        frame=NightChart.Viewport(x,y,.2f)
        pan(x,y)
    }
    private fun zoom(factor:Float) {
        overview=false
        frame=frame.copy(step=(frame.step*factor).coerceIn(.125f,200_000f))
        draw()
    }

    private fun draw() {
        val width=image.width
        val height=image.height
        if(width<=0 || height<=0 || !window.isShowing) return
        val ratio=max(width/400f,height/216f)
        val w=(width/ratio).roundToInt().coerceIn(32,400)
        val h=(height/ratio).roundToInt().coerceIn(32,216)
        if(overview) frame=chart.fit(w,h)
        val raster=pixels?.takeIf { it.width==w && it.height==h } ?:
            Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also {
                pixels=it
                image.setImageDrawable(BitmapDrawable(owner.resources,it).apply { setFilterBitmap(false) })
            }
        raster.setPixels(chart.pixels(w,h,frame),0,w,0,0,w,h)
        image.invalidate()
        info.text=(if(overview) "Session" else "Center ${frame.x}, ${frame.y}")+
            "  ·  ${(w*frame.step).roundToInt()} tiles across"
        image.contentDescription="Explored map. ${title.text}. ${info.text}. Select to center on player."
    }
}
