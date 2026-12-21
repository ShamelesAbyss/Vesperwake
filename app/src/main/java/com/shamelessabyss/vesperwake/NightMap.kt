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
    private var hits:NightHits?=null
    private var painting=0L
    private var editing=false
    private var slot=0
    private var frame=NightChart.Viewport(chart.x,chart.y,.25f)
    private var overview=true
    private val spots=row()
    private val surveyTools=row()
    private val pinTools=row()
    private val tools=rail(row().apply {
        addView(surveyTools)
        addView(pinTools)
    })
    private val pinToggle=control("Pins"){ pinMode(!editing) }
    private val slots=List(NightWaypoint.COUNT) { index ->
        control(NightWaypoint.name(index).toString()) {
            slot=index
            val pin=chart.waypoint(index)
            if(pin==null) draw() else {
                chart.follow(index)
                go(pin.x,pin.y)
                image.announceForAccessibility(pin.directions(chart.x,chart.y))
            }
        }
    }
    private val center=control("Pin center"){ placeCenter() }
    private val erase=control("Clear"){
        chart.erase(slot)
        draw()
        image.announceForAccessibility("Cleared pin "+NightWaypoint.name(slot))
    }
    private val stop=control("Stop following"){ chart.follow(null); pinMode(false) }
    private val caption=rail(row().apply {
        addView(info)
        addView(text("✦ You",Color.WHITE))
        addView(text("Trail",0xffffc772.toInt()))
        addView(text("Water",0xff59bbef.toInt()))
        addView(text("Moss",0xff70d5aa.toInt()))
        addView(text("Rock",0xffb98c9e.toInt()))
        addView(text("Tap to center  ·  Drag to pan  ·  Pins last this session"))
    })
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
        root.addView(caption)
        surveyTools.apply {
            addView(control("Mark footing"){ onMark() })
            addView(control("Manage"){ onManage() })
            addView(control("Survey"){ onSurvey() })
            addView(spots)
        }
        pinTools.apply {
            visibility=View.GONE
            for(choice in slots) addView(choice)
            addView(center)
            addView(erase)
            addView(stop)
            // A non-gesture route to any charted tile, including with TalkBack.
            addView(control("West"){ pan(frame.x-1,frame.y) })
            addView(control("East"){ pan(frame.x+1,frame.y) })
            addView(control("Up"){ pan(frame.x,frame.y-1) })
            addView(control("Down"){ pan(frame.x,frame.y+1) })
        }
        root.addView(row().apply {
            addView(pinToggle)
            addView(tools,LinearLayout.LayoutParams(0,-2,1f))
        })
        miniState()
        image.addOnLayoutChangeListener { _,l,t,r,b,l0,t0,r0,b0 ->
            if(r-l!=r0-l0 || b-t!=b0-t0) draw()
        }
        image.setOnClickListener {
            if(window.isShowing) {
                if(editing) placeCenter() else go(chart.x,chart.y)
            }
        }
        var pressX=0f
        var pressY=0f
        var single=false
        var dragging=false
        var pressedOn=0L
        image.setOnTouchListener { view,event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressX=event.x
                    pressY=event.y
                    pressedOn=painting
                    dragging=false
                    single=true
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> single=false
                MotionEvent.ACTION_MOVE -> if(abs(event.x-pressX)>dp(7) || abs(event.y-pressY)>dp(7))
                    dragging=true
                MotionEvent.ACTION_UP -> if(single) {
                    single=false
                    if(pressedOn!=painting || !window.isShowing || view.width<=0 || view.height<=0)
                        return@setOnTouchListener true
                    val raster=pixels ?: return@setOnTouchListener true
                    val dx=event.x-pressX; val dy=event.y-pressY
                    val drag=dragging || max(abs(dx),abs(dy))>dp(7)
                    if(editing && !drag) {
                        val ink=hits ?: return@setOnTouchListener true
                        placed(chart.pin(slot,ink,ink.pixel(event.x,event.y,view.width,view.height)))
                        return@setOnTouchListener true
                    }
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

    private fun pinMode(open:Boolean) {
        editing=open
        if(open) slot=slots.indices.firstOrNull { chart.waypoint(it)==null } ?: chart.following?.slot ?: 0
        pinToggle.text=if(open) "Done" else "Pins"
        pinToggle.contentDescription=if(open) "Done editing session pins" else "Pins"
        pinToggle.setTextColor(if(open) FieldworkSkin.amber else FieldworkSkin.title)
        surveyTools.visibility=if(open) View.GONE else View.VISIBLE
        pinTools.visibility=if(open) View.VISIBLE else View.GONE
        tools.scrollTo(0,0)
        caption.scrollTo(0,0)
        draw()
        if(open) image.announceForAccessibility("Session pins. Tap charted ground or use Pin center.")
    }

    private fun placeCenter() {
        if(editing && window.isShowing) placed(chart.pin(slot,frame.x,frame.y))
    }

    private fun placed(point:NightWaypoint?) {
        if(point==null) {
            info.text="Uncharted · choose a visible tile for ${NightWaypoint.name(slot)}"
            caption.scrollTo(0,0)
            image.announceForAccessibility(info.text)
            return
        }
        // Disarm after one tap, so a subsequent pan or recenter cannot move it.
        pinMode(false)
        image.announceForAccessibility(point.directions(chart.x,chart.y))
    }

    private fun pinStatus():String {
        for((index,choice) in slots.withIndex()) {
            val name=NightWaypoint.name(index)
            val mark=chart.waypoint(index)
            if(choice.isSelected!=(index==slot)) {
                choice.isSelected=index==slot
                FieldworkSkin.craftButton(choice,index==slot,menuTone=true)
            }
            choice.text=when {
                mark==null -> "$name+"
                chart.following==mark -> "★$name"
                else -> name.toString()
            }
            choice.contentDescription=if(mark==null) "Choose empty pin $name"
                else "Follow "+mark.directions(chart.x,chart.y)
            choice.setTextColor(NightWaypoint.color(index))
        }
        val name=NightWaypoint.name(slot)
        val moving=chart.waypoint(slot)!=null
        erase.isEnabled=moving
        erase.contentDescription="Clear pin $name"
        stop.isEnabled=chart.following!=null
        center.contentDescription="Set pin $name at center ${frame.x}, ${frame.y}"
        return "Tap a charted tile to "+(if(moving) "move" else "set")+" $name"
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
        painting++
        hits=if(editing) hits?.takeIf { it.width==w && it.height==h } ?: NightHits(w,h) else null
        raster.setPixels(chart.pixels(w,h,frame,hits),0,w,0,0,w,h)
        image.invalidate()
        val active=chart.following
        val guidance=if(editing) pinStatus()+"  ·  " else ""
        val bearing=active?.let { it.directions(chart.x,chart.y)+"  ·  " }.orEmpty()
        info.setTextColor(if(editing) NightWaypoint.color(slot) else active?.color ?: 0xffb7e9e4.toInt())
        info.text=guidance+bearing+(if(overview) "Session" else "Center ${frame.x}, ${frame.y}")+
            "  ·  ${(w*frame.step).roundToInt()} tiles across"
        val action=if(editing) "Select to pin the center this session." else "Select to center on player."
        image.contentDescription="Explored map. ${title.text}. ${info.text}. $action"
    }
}
