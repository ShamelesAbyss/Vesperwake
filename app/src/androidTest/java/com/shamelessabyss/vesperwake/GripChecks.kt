// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.os.SystemClock
import android.view.MotionEvent
import com.shamelessabyss.vesperwake.core.ControlProfile
import com.shamelessabyss.vesperwake.core.VerticalGrip
import kotlin.math.abs

/** Real touch packets and the same packed draw list the Vulkan bridge receives. */
internal object GripChecks {
    fun verify() {
        val batch=LumenQuadBatch(200,200)
        for((w,h) in listOf(540 to 1200,1040 to 850,541 to 1199,1648 to 720))
            for(mirror in listOf(true,false)) {
                val profile=ControlProfile(fixed=false,mirrored=mirror,stickJump=true,stickDown=true)
                val hud=MobileHud({},{_,_->})
                hud.size(w,h,1.5f)
                hud.profile(profile)
                fun draw():Int {
                    batch.clear()
                    hud.drawLumen(batch,hud.intent)
                    check(batch.dropped==0)
                    return batch.count
                }
                val idle=draw()
                check(idle in 70..95 && !hud.intent.moveHeld && hud.intent.moveStick==null) { "idle=$idle, screen=$w x $h, mirrored=$mirror, intent=${hud.intent}" }
                val cx=(batch.floats[0]+batch.floats[2])*.5f
                check((cx>w*.5f)==mirror)
                hud.profile(profile.copy(stickJump=false))
                check(draw()==idle-14)
                hud.profile(profile.copy(stickDown=false))
                check(draw()==idle-7)
                hud.profile(profile.copy(restingGuide=false))
                check(draw()==0)
                val x=w*(if(mirror).76f else .24f)
                val y=h*.79f
                val start=SystemClock.uptimeMillis()
                val grip=VerticalGrip()
                fun send(action:Int,dy:Float=0f) {
                    val ev=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,x,y+dy,0)
                    try { check(hud.handle(ev)) } finally { ev.recycle() }
                    if(action==MotionEvent.ACTION_CANCEL)grip.reset()
                    else grip.sample(hud.intent,true,profile)
                }
                send(MotionEvent.ACTION_DOWN)
                val pose=checkNotNull(hud.intent.moveStick)
                check(abs(pose.originX-x)<.01 && draw()==idle)
                send(MotionEvent.ACTION_MOVE,-pose.radius.toFloat())
                check(grip.take(true,true) && !grip.take(true,true))
                send(MotionEvent.ACTION_MOVE,pose.radius.toFloat())
                check(grip.descending(profile))
                send(MotionEvent.ACTION_CANCEL)
                check(!grip.descending(profile) && !hud.intent.moveHeld && draw()==0)
            }
        println("GRIP_GUIDE_PASS eight mirrored and standard layouts, both toggles, fresh touch, jump, crouch and cancel")
    }
}
