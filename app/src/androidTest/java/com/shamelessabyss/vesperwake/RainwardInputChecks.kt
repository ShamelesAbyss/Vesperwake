// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.shamelessabyss.vesperwake.core.*

/** Detached UI and worker replay. Samples are ordinary WLD1 phase transitions. */
internal object RainwardInputChecks {
    private data class Finger(val id:Int,val x:Float,val y:Float)

    fun verify(context:Context,w:Int,h:Int,density:Float,mirror:Boolean) {
        val hud=MobileHud({}, { _,_ -> })
        hud.profile(ControlProfile(mirrored=mirror,fixed=false,autoMine=true,pinch=true))
        hud.size(w,h,density)
        val cursor=AureliaCursor(context) { hud.rearmAim() }
        fun scene(id:Int,phase:Int=1,session:Long=42L)=WaterRoad(
            IntArray(28).apply { this[27]=0x54524c31 },session,
            IntArray(28).apply {
                this[0]=0x574c4431;this[2]=52;this[3]=110
                this[11]=id;this[14]=if(id==0)0 else phase
            },RootsPanel(0,IntArray(28).apply {this[7]=100},IntArray(0),IntArray(0)))
        fun paint(road:WaterRoad)=cursor.camera(.5,7.28,w*.5f,h*.5f,w/24f,road)
        fun resolve(road:WaterRoad)=cursor.resolve(hud.intent,.5,7.28,road)
        val hunt=scene(1)
        val field=scene(0)
        paint(hunt)
        cursor.press(combat=true)
        cursor.drag(.9f,.16f)
        check(resolve(hunt).mineRequested)
        // The worker sees the first post-hunt snapshot before the UI paints it.
        check(!resolve(field).mineRequested) { "held hunt strike leaked into mining" }
        paint(field)
        check(!cursor.held && !resolve(field).mineRequested)
        check(!cursor.finish(.8f,.1f,true))
        cursor.release()

        // Lock-on transports the player's bearing across windup, active,
        // and recovery ticks. It cannot authorize another boss or free aim.
        val other=scene(2)
        val reopened=scene(1,session=43)
        for(next in listOf(field,other,reopened)) {
            paint(hunt)
            cursor.lock(hunt,null,false)
            cursor.press(combat=true)
            val press=checkNotNull(cursor.stroke)
            val queued=cursor.encounter
            val same=scene(1,phase=3)
            paint(same)
            check(queued.admits(cursor.encounter,same))
            check(resolve(same).locked && cursor.held && press.allows(true,false))
            check(!queued.admits(cursor.encounter,next))
            paint(next)
            check(!cursor.held && !cursor.locked && !press.allows(false,true))
            check(!cursor.finish(0f,0f,true) && !resolve(next).mineRequested)
            cursor.release()
            paint(hunt)
            check(!queued.admits(cursor.encounter,hunt)) // even after a rematch
            cursor.press(combat=true)
            cursor.drag(-.8f,-.3f)
            check(resolve(hunt).let { it.mineRequested && it.aimX<0 })
            cursor.release()
        }

        // Actual LEV1 pair at the Tiny spawn after weapon draw. Confirm
        // healthy patrol tracking, then cross into a hunt while Use is held.
        paint(field)
        val pair=intArrayOf(0x4c455631,0,0,2,0,0,0,0,393235,286,474,40,393235,-222,474,40)
        val live=LeviathanScene.decode(pair,pair.size,checkNotNull(field.wild))
        val foe=checkNotNull(PatrolLock.select(field,live,31,.5,7.279,9.0,7.0,null,null){_,_->true})
        cursor.lock(field,foe,true)
        cursor.press(combat=true)
        check(resolve(field).locked)
        val shot=cursor.encounter
        check(!shot.admits(cursor.encounter,hunt))
        paint(hunt)
        check(!cursor.held && !cursor.locked && !resolve(hunt).mineRequested)

        // Replay a retained joystick and a second thumb through a handoff.
        val start=SystemClock.uptimeMillis()
        fun send(action:Int,vararg fingers:Finger):WorldPoint? {
            val props=Array(fingers.size){ i -> MotionEvent.PointerProperties().apply {
                id=fingers[i].id;toolType=MotionEvent.TOOL_TYPE_FINGER
            }}
            val coords=Array(fingers.size){ i -> MotionEvent.PointerCoords().apply {
                x=fingers[i].x;y=fingers[i].y;pressure=1f;size=.1f
            }}
            val event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,fingers.size,
                props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
            try{
                val tap=if(hud.accepts(event))cursor.touch(event,hud.cameraBoundary,false,false) else null
                check(hud.handle(event))
                return tap
            }finally{event.recycle()}
        }
        val add=MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val drop=MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val left=Finger(31,w*(if(mirror).8f else .2f),h*.79f)
        val moved=left.copy(x=left.x+w*.12f)
        val right=Finger(8,w-left.x,left.y)
        val aimed=right.copy(y=h*.63f)
        send(MotionEvent.ACTION_DOWN,left)
        send(add,left,right)
        send(MotionEvent.ACTION_MOVE,moved,aimed)
        val walking=hud.intent.moveAxis
        check(walking>.1 && resolve(hunt).mineRequested)
        check(!resolve(field).mineRequested)
        paint(field)
        send(MotionEvent.ACTION_MOVE,moved,aimed)
        check(resolve(field).let { it.moveAxis==walking && it.aimActive && !it.mineRequested })
        send(MotionEvent.ACTION_MOVE,moved,right)
        send(MotionEvent.ACTION_MOVE,moved,aimed)
        check(resolve(field).mineRequested)
        send(drop,moved,aimed)

        // An upper world tap that starts on a different opponent cannot
        // turn into a one-frame attack on release. A fresh tap still works.
        val upper=Finger(17,w*.55f,h*.42f)
        send(add,moved,upper)
        check(cursor.direct)
        paint(hunt)
        check(send(drop,moved,upper)==null && !cursor.direct)
        check(hud.intent.moveAxis==walking)
        send(add,moved,upper)
        check(send(drop,moved,upper)!=null)
        send(MotionEvent.ACTION_UP,moved)
        check(hud.intent.moveAxis==0.0 && !resolve(hunt).mineRequested)
    }
}
