// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.*
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Edit an isolated copy while the expedition is paused. The source views
 * supply their real sprites, stock, portrait and selection without receiving touches. */
internal fun editAurelia(owner:Activity, deck:NightDeck, prefs:SharedPreferences,
    key:String, defaults:NightLayout, start:NightLayout, initialAlpha:Int,initialHidden:Int):AlertDialog {
    val dp=owner.resources.displayMetrics.density
    val minimum=ceil(48*dp).toInt()
    val labels=listOf("Hero","Belt","Map","Pack","Pause","Jump","Attack","Guard","Hook","Mount","Ward","Interact",
        "Smart Cursor","Aim mode","Target lock","Auto select","Profile")
    val title=TextView(owner).apply {
        gravity=Gravity.CENTER
        setTextColor(0xffffde99.toInt())
        textSize=14f
        setPadding(0,(5*dp).toInt(),0,(5*dp).toInt())
    }
    var hidden=initialHidden
    var draft=start
    var selected=6
    var alphaPct=initialAlpha
    val preview=object:View(owner) {
        val ink=Paint(Paint.ANTI_ALIAS_FLAG)
        var zoom=1f
        var ox=0f
        var oy=0f
        var dx=0
        var dy=0
        var pointer=-1
        var origin=start
        var over=-1
        var blocked=false
        fun refresh() {
            val size=(draft.boxes[selected].h/dp).roundToInt()
            val hint=when {
                hidden and (1 shl selected)!=0 -> "Hidden · tap Hide to restore"
                blocked -> "Move clear of other buttons"
                over>=0 -> "Swap with "+labels[over]
                else -> "Drag to move or swap actions"
            }
            title.text=labels[selected]+" · "+size+" dp   "+hint
            contentDescription=title.text
            invalidate()
        }
        fun resize(by:Int) {
            val a=draft.boxes[selected]
            val size=(a.h+by*dp).roundToInt().coerceIn(minimum,minimum*2)
            val next=draft.adjusted(selected,a.x+a.w/2,a.y+a.h/2,size,minimum)
            blocked=next===draft && size!=a.h
            draft=next
            refresh()
        }
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            zoom=minOf(w.toFloat()/start.width,h.toFloat()/start.height).coerceAtLeast(.001f)
            ox=(w-start.width*zoom)/2
            oy=(h-start.height*zoom)/2
        }
        override fun onDraw(c:Canvas) {
            c.save()
            c.translate(ox,oy)
            c.scale(zoom,zoom)
            ink.style=Paint.Style.FILL
            ink.color=0xff302743.toInt()
            c.drawRect(0f,0f,start.width.toFloat(),start.height.toFloat(),ink)
            ink.color=0x224ecfbf
            for(i in 1..9) {
                val x=i*start.width/10f
                val y=i*start.height/10f
                c.drawRect(x,0f,x+dp,start.height.toFloat(),ink)
                c.drawRect(0f,y,start.width.toFloat(),y+dp,ink)
            }
            for((i,a) in draft.boxes.withIndex()) {
                val view=deck.getChildAt(i)
                c.save()
                c.translate(a.x.toFloat(),a.y.toFloat())
                val w=a.w.toFloat()
                val h=a.h.toFloat()
                c.saveLayerAlpha(0f,0f,w,h,if(hidden and (1 shl i)!=0)55 else if(i>=2)alphaPct*255/100 else 255)
                c.scale(w/view.width.coerceAtLeast(1),h/view.height.coerceAtLeast(1))
                view.draw(c)
                c.restore()
                if(i==selected || i==over) {
                    ink.style=Paint.Style.STROKE
                    ink.strokeWidth=2*dp
                    ink.color=(if(blocked)0xffff8574 else if(i==over)0xff7afbd8 else 0xffffce76).toInt()
                    c.drawRoundRect(dp,dp,w-dp,h-dp,6*dp,6*dp,ink)
                }
                c.restore()
            }
            c.restore()
        }
        override fun onTouchEvent(e:MotionEvent):Boolean {
            if(e.actionMasked==MotionEvent.ACTION_CANCEL) {
                if(pointer>=0) draft=origin
                pointer=-1;over=-1;blocked=false;refresh()
                return true
            }
            if(e.actionMasked==MotionEvent.ACTION_DOWN)pointer=e.getPointerId(0)
            val p=e.findPointerIndex(pointer)
            if(p<0)return true
            val x=((e.getX(p)-ox)/zoom).roundToInt()
            val y=((e.getY(p)-oy)/zoom).roundToInt()
            fun hit(layout:NightLayout)=layout.boxes.indexOfFirst { x in it.x until it.x+it.w && y in it.y until it.y+it.h }
            if(e.actionMasked==MotionEvent.ACTION_DOWN) {
                val i=hit(draft)
                if(i<0){pointer=-1;return true}
                selected=i
                origin=draft
                val b=origin.boxes[i]
                dx=b.x+b.w/2-x;dy=b.y+b.h/2-y
                blocked=false;over=-1
            } else if(e.actionMasked==MotionEvent.ACTION_MOVE || e.actionMasked==MotionEvent.ACTION_UP ||
                (e.actionMasked==MotionEvent.ACTION_POINTER_UP && e.actionIndex==p)) {
                val b=origin.boxes[selected]
                val other=hit(origin)
                over=if(selected>=5 && other>=5 && other!=selected)other else -1
                draft=if(over>=0)origin.swapActions(selected,over)
                    else origin.adjusted(selected,x+dx,y+dy,b.h,minimum)
                blocked=draft===origin
                if(e.actionMasked!=MotionEvent.ACTION_MOVE){pointer=-1;over=-1}
            }
            refresh()
            return true
        }
    }
    val controls=LinearLayout(owner)
    fun button(label:String,desc:String,action:()->Unit)=Button(owner).apply {
        text=label; contentDescription=desc; textSize=14f; isAllCaps=false
        setPadding(0,0,0,0); minWidth=0; minimumWidth=0
        setOnClickListener { action() }
        controls.addView(this,LinearLayout.LayoutParams(0,minimum,1f))
    }
    button("−","Shrink selected control") {preview.resize(-4)}
    button("+","Enlarge selected control") {preview.resize(4)}
    lateinit var opacity:Button
    opacity=button("$alphaPct%","Change button opacity") {
        alphaPct=if(alphaPct<=40)100 else (alphaPct-15).coerceAtLeast(40)
        opacity.text="$alphaPct%"
        preview.invalidate()
    }
    button("Next","Select next control") {
        selected=(selected+1)%labels.size;preview.blocked=false;preview.refresh()
    }
    button("Hide","Toggle selected auxiliary button") {
        if(selected>=12) {
            hidden=hidden xor (1 shl selected)
            preview.refresh()
        } else title.text="Select a small targeting control first"
    }
    button("Reset","Restore this layout") {
        draft=defaults;hidden=0;alphaPct=100;opacity.text="100%";preview.blocked=false;preview.refresh()
    }
    preview.refresh()
    val body=LinearLayout(owner).apply {
        orientation=LinearLayout.VERTICAL
        setBackgroundColor(0xff171225.toInt())
        addView(title)
        addView(preview,LinearLayout.LayoutParams(-1,0,1f))
        addView(controls)
    }
    return AlertDialog.Builder(owner).setView(body)
        .setNegativeButton("Cancel",null)
        .setPositiveButton("Save") { _,_ ->
            val edit=prefs.edit().putInt(key+"_opacity",alphaPct).putInt(key+"_hidden",hidden)
            if(draft==defaults)edit.remove(key) else edit.putString(key,draft.record())
            edit.apply()
            deck.requestLayout()
        }.create().apply { setOnShowListener {
            getButton(AlertDialog.BUTTON_POSITIVE)?.isAllCaps=false
            window?.setLayout(-1,-1)
        } }
}
