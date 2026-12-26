package com.shamelessabyss.vesperwake

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent

/** Real MotionEvent packets into the detached HUD; not a physical fold or InputDispatcher claim. */
internal fun verifyMobileHudStreamFence() {
    val hud=MobileHud({}, { _,_ -> })
    hud.size(480,400,1f)
    val downAt=SystemClock.uptimeMillis()
    data class Pointer(val id:Int,val x:Float,val y:Float)
    val left=Pointer(4,80f,300f)
    val moved=left.copy(x=130f)
    val right=Pointer(11,390f,300f)
    val aimed=right.copy(x=433f)
    fun send(action:Int,vararg pointers:Pointer) {
        val properties=Array(pointers.size) { i ->
            MotionEvent.PointerProperties().apply { id=pointers[i].id; toolType=MotionEvent.TOOL_TYPE_FINGER }
        }
        val coordinates=Array(pointers.size) { i ->
            MotionEvent.PointerCoords().apply { x=pointers[i].x; y=pointers[i].y; pressure=1f; size=.1f }
        }
        val e=MotionEvent.obtain(downAt,SystemClock.uptimeMillis(),action,pointers.size,properties,
            coordinates,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
        try { check(hud.handle(e)) } finally { e.recycle() }
    }
    fun checkNeutral() {
        // Fixed controls leave the resting grips visible; no stale pointer
        // may reclaim movement, aim, or mining during a geometry transition.
        val i=hud.intent
        check(i.moveAxis==0.0 && i.moveVerticalAxis==0.0)
        check(!i.aimActive && !i.mineRequested && i.aimX==0.0 && i.aimY==0.0)
        val move=checkNotNull(i.moveStick)
        val aim=checkNotNull(i.aimStick)
        check(move.dx==0.0 && move.dy==0.0 && aim.dx==0.0 && aim.dy==0.0)
    }
    send(MotionEvent.ACTION_DOWN,left)
    send(MotionEvent.ACTION_MOVE,moved)
    check(hud.intent.moveAxis>0.5)
    hud.size(480,380,1f) // external geometry reset while Android can still deliver the old stream
    checkNeutral()
    send(MotionEvent.ACTION_MOVE,moved)
    send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),moved,right)
    send(MotionEvent.ACTION_MOVE,moved,aimed)
    checkNeutral()
    send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),moved,aimed)
    send(MotionEvent.ACTION_UP,moved)
    send(MotionEvent.ACTION_DOWN,right)
    send(MotionEvent.ACTION_MOVE,aimed)
    check(hud.intent.aimActive && hud.intent.aimX>0.5)
    send(MotionEvent.ACTION_CANCEL,aimed)
    checkNeutral()
    // A second fresh two-finger stream still owns and controls both sticks normally.
    send(MotionEvent.ACTION_DOWN,left)
    send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),left,right)
    send(MotionEvent.ACTION_MOVE,moved,aimed)
    check(hud.intent.moveAxis>0.5 && hud.intent.aimActive)
    // There is no requirement for a separate MOVE before a pointer edge.
    // Both intent and release ownership must match these new coordinates.
    val extra=Pointer(17,240f,100f)
    send(MotionEvent.ACTION_POINTER_DOWN or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),left,aimed,extra)
    check(hud.intent.moveAxis==0.0 && hud.intent.mineRequested)
    send(MotionEvent.ACTION_POINTER_UP or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),moved,right,extra)
    check(hud.intent.moveAxis>0.5 && hud.intent.aimHeld && !hud.intent.aimActive && !hud.intent.mineRequested)
    send(MotionEvent.ACTION_CANCEL,moved,aimed)
}

/** Keep the real listener under the Android thumb job. This detached
 * button tests ordering, the following window test exercises routing. */
internal fun verifyJumpContact(context:android.content.Context) {
    var count=0
    var active=true
    val jump=android.widget.Button(context)
    jump.layout(0,0,128,128)
    jump.jumpOnContact({active}) { count++ }
    fun send(action:Int) {
        val time=SystemClock.uptimeMillis()
        val e=MotionEvent.obtain(time,time,action,64f,64f,0)
        try { check(jump.dispatchTouchEvent(e)) } finally { e.recycle() }
    }
    send(MotionEvent.ACTION_DOWN)
    check(count==1 && jump.isPressed)
    send(MotionEvent.ACTION_MOVE)
    send(MotionEvent.ACTION_UP)
    check(count==1 && !jump.isPressed)
    check(jump.performClick() && count==2)
    send(MotionEvent.ACTION_DOWN)
    send(MotionEvent.ACTION_CANCEL)
    check(count==3 && !jump.isPressed)
    active=false
    send(MotionEvent.ACTION_DOWN)
    send(MotionEvent.ACTION_UP)
    check(count==3)
}
