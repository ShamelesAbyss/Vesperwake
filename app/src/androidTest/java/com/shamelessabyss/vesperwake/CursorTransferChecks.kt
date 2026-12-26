// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.shamelessabyss.vesperwake.core.*

/** Detached Android replay. Run on the UI lane in a host or instrumentation
 * fixture so a real player's targeting and layout records are never opened. */
internal object CursorTransferChecks {
    private data class Finger(val id:Int,val x:Float,val y:Float)

    fun verify(context:Context,w:Int,h:Int,density:Float,mirror:Boolean) {
        val fixture=context.getSharedPreferences("fixture_transfer_19",0)
        val scope=object:ContextWrapper(context) {
            override fun getSharedPreferences(name:String?,mode:Int):SharedPreferences {
                check(name=="night_hud")
                return fixture
            }
        }
        val pane=if(w>=600*density)"wide" else "cover"
        check(fixture.edit().clear().putInt("current_"+pane,2).commit())
        try {
            val hud=MobileHud({}, { _,_ -> })
            hud.profile(ControlProfile(mirrored=mirror,fixed=false,autoMine=true,pinch=true))
            hud.size(w,h,density)
            var changes=0
            val cursor=AureliaCursor(scope) { hud.rearmAim();changes++ }
            cursor.pane(pane)
            cursor.camera(.5,7.28,w*.5f,h*.5f,w/24f,null)
            fun aim()=cursor.resolve(hud.intent,.5,7.28,null)
            val start=SystemClock.uptimeMillis()
            fun send(action:Int,vararg f:Finger):WorldPoint? {
                val props=Array(f.size){ i -> MotionEvent.PointerProperties().apply {
                    id=f[i].id;toolType=MotionEvent.TOOL_TYPE_FINGER
                }}
                val coords=Array(f.size){ i -> MotionEvent.PointerCoords().apply {
                    x=f[i].x;y=f[i].y;pressure=1f;size=.1f
                }}
                val e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,f.size,
                    props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
                try {
                    val tap=if(hud.accepts(e))cursor.touch(e,hud.cameraBoundary,false,true) else null
                    check(hud.handle(e))
                    return tap
                } finally { e.recycle() }
            }
            val lower=Finger(7,w*(if(mirror).2f else .8f),h*.79f)
            val edge=lower.copy(y=h*.63f)
            val first=Finger(31,w*.6f,h*.45f)
            val next=Finger(1,w*.43f,h*.42f)
            val add=MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            val drop=MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            send(MotionEvent.ACTION_DOWN,lower)
            send(MotionEvent.ACTION_MOVE,edge)
            check(hud.intent.mineRequested && !aim().mineRequested && !cursor.fire)
            cursor.cycle() // Building (Aim Only) -> Mining (Aim and Use)
            check(cursor.fire && aim().aimY<-.9 && !aim().mineRequested)
            // A near-vertical stick stays in its shaft without changing
            // the actual direction submitted to grapple and attack.
            send(MotionEvent.ACTION_MOVE,edge)
            val drift=edge.copy(x=lower.x+(lower.y-edge.y)*.14f)
            send(MotionEvent.ACTION_MOVE,drift)
            val bearing=aim()
            check(bearing.pickLane==ToolRay.PickLane.UP && bearing.aimX>.13 && !bearing.mineRequested)
            check(kotlin.math.abs(bearing.aimX-hud.intent.aimX)<1e-9 &&
                kotlin.math.abs(bearing.aimY-hud.intent.aimY)<1e-9)
            send(MotionEvent.ACTION_MOVE,edge)
            check(!aim().mineRequested)
            send(MotionEvent.ACTION_MOVE,lower)
            send(MotionEvent.ACTION_MOVE,edge)
            check(aim().mineRequested)
            cursor.toggleSmart()
            check(aim().aimActive && !aim().mineRequested)
            cursor.toggleFire()
            send(MotionEvent.ACTION_MOVE,lower)
            send(MotionEvent.ACTION_MOVE,edge)
            check(!aim().mineRequested)
            cursor.toggleFire()
            check(changes==4 && !aim().mineRequested)
            send(MotionEvent.ACTION_UP,edge)
            send(MotionEvent.ACTION_DOWN,first)
            check(cursor.direct)
            cursor.press(true)
            cursor.drag(1f,-.12f)
            cursor.drag(1f,-.14f)
            check(cursor.dragging && !cursor.direct)
            cursor.release()
            send(add,first,next)
            check(!cursor.direct && !aim().mineRequested)
            check(send(drop,first,next)==null)
            send(MotionEvent.ACTION_UP,first)
            // With all old contacts lifted, a fresh release is exact again.
            send(MotionEvent.ACTION_DOWN,first)
            check(cursor.direct && send(MotionEvent.ACTION_UP,first)!=null)
            send(MotionEvent.ACTION_DOWN,first)
            cursor.cycle()
            send(add,first,next)
            check(!cursor.direct && send(drop,first,next)==null)
            check(send(MotionEvent.ACTION_UP,first)==null)
            check(cursor.smart)
            cursor.press()
            cursor.drag(1f,-.12f)
            cursor.drag(1f,-.14f)
            check(aim().pickLane==ToolRay.PickLane.RIGHT && aim().aimY<-.13)
            cursor.drag(0f,0f)
            check(!aim().mineRequested)
            cursor.drag(1f,-.14f)
            check(aim().pickLane!=ToolRay.PickLane.RIGHT)
            cursor.release()
            send(MotionEvent.ACTION_DOWN,lower)
            hud.size(w,h-8,density)
            send(add,lower,next)
            check(!cursor.direct && send(drop,lower,next)==null)
            send(MotionEvent.ACTION_UP,lower)
            checkFinalAim(cursor,(56*density).toInt())
        } finally { check(fixture.edit().clear().commit()) }
    }

    private fun checkFinalAim(cursor:AureliaCursor,side:Int) {
        val knob=UseContact()
        val center=side*.5f
        val left=side*.12f
        val up=side*.15f
        fun start(combat:Boolean) {
            knob.begin(7,center,center)
            cursor.press(combat)
        }
        fun finish(x:Float,y:Float):Boolean {
            check(knob.finish(31,center,center,side,side)==null && knob.owner==7)
            check(knob.finish(7,x,y,side,side)==true)
            check(knob.finish(7,x,y,side,side)==null)
            return cursor.finish(knob.dx,knob.dy,true)
        }
        for(combat in listOf(false,true)) {
            // DOWN and UP with no MOVE must respect the new direction once.
            start(combat)
            check(finish(left,up) && !cursor.finish(knob.dx,knob.dy,true))
            val bearing=cursor.resolve(MobileIntent(),.5,7.28,null)
            check(bearing.aimX<-.6 && bearing.aimY<-.5 && !bearing.mineRequested)
            cursor.release()
            // A lift at neutral cancels, including a previously live swing.
            start(combat)
            cursor.drag(.75f,.12f)
            check(!finish(center,center))
            check(!cursor.resolve(MobileIntent(),.5,7.28,null).mineRequested)
            cursor.release()
            start(combat)
            cursor.drag(.75f,.12f)
            check(finish(left,up)==combat) // a working pick never receives a trailing tap
            cursor.release()
            start(combat)
            check(finish(center,center))
            cursor.release()
        }
        start(true)
        cursor.stroke!!.onDown=true
        check(!finish(center,center)) // lock already requested on DOWN
        cursor.release()
        cursor.toggleFire()
        start(true)
        check(!finish(left,up)) // Aim Only keeps the bearing
        cursor.release()
        check(cursor.resolve(MobileIntent(),.5,7.28,null).aimX<-.6)
    }
}
