// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.Button
import androidx.core.view.ViewCompat

/** Preserve native Mount clicks and pointer splitting. A swipe never
 * clicks Mount, even if Rust refuses the move or a cooldown starts. */
internal class SaddleButton(private val button:Button,private val press:()->SaddlePress?,
                            private val send:(SaddlePress,Int)->Boolean) {
    private val gesture=SaddleFlick()
    private var captured=false
    private var stamp:SaddlePress?=null
    private var state=EvadeState.HIDDEN
    private var left=-1
    private var right=-1

    init {
        val slop=ViewConfiguration.get(button.context).scaledTouchSlop
        button.addOnLayoutChangeListener { v,l,t,r,b,oldL,oldT,oldR,oldB ->
            // A remap can move a held button under a stationary thumb.
            if(captured && (l!=oldL || t!=oldT || r!=oldR || b!=oldB)){
                gesture.cancel();stamp=null;v.isPressed=false
            }
        }
        button.setOnTouchListener { view,e ->
            if(e.actionMasked==MotionEvent.ACTION_DOWN) {
                gesture.cancel()
                stamp=press()
                captured=stamp!=null && gesture.begin(e.getPointerId(0),e.x,e.y,e.eventTime,
                    view.width,view.height,view.resources.displayMetrics.density,slop)
                if(captured)view.isPressed=true
                return@setOnTouchListener captured
            }
            if(!captured)return@setOnTouchListener false
            val end=e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_POINTER_UP
            val index=if(gesture.owner>=0)e.findPointerIndex(gesture.owner) else -1
            if(e.actionMasked==MotionEvent.ACTION_CANCEL || index<0) {
                gesture.cancel();stamp=null;view.isPressed=false
            } else if(e.actionMasked==MotionEvent.ACTION_MOVE || end && e.actionIndex==index) {
                val saved=stamp
                val result=gesture.sample(e.getPointerId(index),e.getX(index),e.getY(index),e.eventTime,end)
                if(result!=SaddleFlick.Result.WAIT) {
                    view.isPressed=false;stamp=null
                    val live=press()
                    if(saved!=null && live!=null && saved.matches(live.session,live.controls,live.tool)) {
                        when(result) {
                            SaddleFlick.Result.TAP -> view.performClick()
                            SaddleFlick.Result.LEFT -> send(saved,-1)
                            SaddleFlick.Result.RIGHT -> send(saved,1)
                            else -> Unit
                        }
                    }
                }
            }
            if(e.actionMasked==MotionEvent.ACTION_CANCEL || e.actionMasked==MotionEvent.ACTION_UP)captured=false
            true
        }
    }

    fun update(next:EvadeState) {
        if(state==next)return
        state=next
        if(left>=0)ViewCompat.removeAccessibilityAction(button,left)
        if(right>=0)ViewCompat.removeAccessibilityAction(button,right)
        left=-1;right=-1
        if(next==EvadeState.READY) {
            left=ViewCompat.addAccessibilityAction(button,"Dodge left"){_,_->press()?.let { send(it,-1) }==true}
            right=ViewCompat.addAccessibilityAction(button,"Dodge right"){_,_->press()?.let { send(it,1) }==true}
        }
        val hint=when(next) {
            EvadeState.READY -> "Flick left or right to dodge"
            EvadeState.REST -> "Dodge recovering"
            EvadeState.BLOCKED -> "Dodge unavailable"
            EvadeState.HIDDEN -> null
        }
        ViewCompat.setStateDescription(button,hint)
        button.tooltipText=if(hint==null)"Mount" else "Mount · $hint"
    }
}
