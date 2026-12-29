// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.MobileInput
import java.util.UUID
import kotlin.math.abs

/** Flat ground at the Tiny 142 landing. Feed an ordinary thumb drag into
 * Rust and read contact from that step, never from a save or input intent. */
internal object PivotJourney {
    fun verify(runner: Instrumentation): String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x6767676767676767L
            val fresh=checkNotNull(rt.forgeCreate(142,UUID(id,id),0,1,null,IntArray(24)))
            check(rt.worldDecode(fresh)>0)
            val p=DoubleArray(3)
            val m=LongArray(4)
            val stock=IntArray(6)
            check(rt.worldReadSnapshot(p,stock,m)==0 && m[0]==0L)
            val stick=MobileInput()
            stick.configure(988.0,869.0,100.0,deadZone=.15,fixed=true,dragAnywhere=true,
                smoothMovement=true,followThumb=true)
            val pivot=HeroPivot()
            var mask=0
            fun drag(percent:Int) {
                if(percent==0)check(stick.up(0)) else {
                    if(!stick.snapshot().moveHeld)check(stick.down(0,210.0,710.0))
                    check(stick.move(0,210.0+percent,710.0))
                }
            }
            fun tick(expected:Int = -1,jump:Boolean=false):Double {
                val before=m[0]
                val x=p[0]
                val y=p[1]
                val flags=rt.worldStepTick(stick.snapshot().moveAxis,jump,p,m)
                check(flags>=0 && m[0]==before+1 && m[2]==flags.toLong())
                val grounded=flags and 1!=0
                val dx=p[0]-x
                pivot.face(dx)
                val frame=pivot.observe(m[0],p[0],p[1],grounded,true)
                check(frame==expected) { "Pivot tick ${m[0]} dx=$dx grounded=$grounded frame=$frame expected=$expected" }
                if(frame>=0) {
                    check(grounded && abs(p[1]-y)<1e-6)
                    check(if(frame in 4..7)dx==0.0 else pivot.left==(dx<0) && abs(dx)>=.04)
                    mask=mask or (1 shl frame)
                }
                if(jump)check(!grounded && flags and 2!=0 && p[1]<y)
                return dx
            }

            fun stroke(percent:Int,first:Int,ticks:Int=8):Double {
                drag(percent)
                val dx=tick(first)
                for(i in 1 until ticks)tick(first+i/2)
                return dx
            }
            // The last small landing adjustment happens on tick seven.
            // Accelerating in the same direction must not restart launch.
            repeat(10) { tick() }
            val launch=stroke(62,8,4)
            check(launch>=.055 && launch<=.075)
            val full=stroke(100,10,4)
            check(full>launch)
            repeat(2) { tick() }
            val reverse=stroke(-100,0)
            check(abs(reverse+full)<1e-9 && pivot.left)
            repeat(2) { tick() }
            check(stroke(0,4)==0.0 && pivot.left)
            repeat(2) { tick() }
            check(mask==0xfff)

            stroke(100,8)
            tick()
            stroke(-100,0,2)
            tick(jump=true)
            val interrupt=m[0]
            tick()
            drag(0)
            repeat(42) { tick() }
            check(m[2] and 1L!=0L)

            // Stop on the very first braking frame. The world must reopen
            // motionless without inheriting the previous body's recoil.
            stroke(-100,8,4)
            stroke(0,4,1)
            val saved=checkNotNull(rt.worldEncode())
            val at=m[0]
            val still=p.copyOf()
            runner.runOnMainSync { rt.close() }
            rt=EidolithNativeRuntime()
            check(rt.start() && rt.worldDecode(saved)>0 && saved.contentEquals(rt.worldEncode()))
            pivot.clear()
            val after=IntArray(6)
            check(rt.worldReadSnapshot(p,after,m)==0 && m[0]==at && p.contentEquals(still) && stock.contentEquals(after))
            repeat(8) { check(tick()==0.0 && m[2] and 1L!=0L) }
            // Drive a full throw each way on the same reopened shelf.
            // Observe the fitted pose, not just the eight-tick event token.
            val field=RootsPanel(0,IntArray(28).apply { this[7]=70 },IntArray(0),IntArray(0))
            fun roll(side:Int,turn:Boolean) {
                drag(100*side)
                val start=p[0]
                var planted=0.0
                for(i in 0..9) {
                    val dx=tick(if(i>=8) -1 else (if(turn)0 else 8)+i/2)
                    check(abs(dx-side*.11)<1e-8 && pivot.facingLeft==(side<0))
                    for(alpha in listOf(.0,.5,1.0)) {
                        val base=PivotStep.roll(TrailPose.RUN_2,pivot.frame,dx,field,true,
                            pivot.travel,pivot.turn,alpha)
                        val pose=Windrunner.layer(base,field,pivot.sprinting)
                        val phase=i-(if(turn)3 else 2)
                        if(i<4)check(pose.pivotStep==(if(turn)0 else 8)+i)
                        else if(i<8)check(pose.slot==TrailPose.RUN_0.slot+phase)
                        else check(pose.windStep==phase)
                        if(i<3 && alpha==.5) {
                            val heel=(p[0]-start-dx*.5)*side*32+pose.heel
                            if(i==0)planted=heel
                            check(pose.heelY==44 && abs(heel-planted)<1.1)
                        }
                    }
                }
            }
            roll(1,false)
            roll(-1,true)
            drag(0)
            repeat(4){ tick(4+it/2); check(pivot.facingLeft) }
            drag(100)
            tick(8)
            drag(0)
            repeat(3){ tick(); check(!pivot.facingLeft) }
            return "PIVOT_JNI_PASS seed=142 frames=12 dx=$launch,$full,$reverse,0 jump=$interrupt cold=$at\n" +
                DownstepJourney.verify(rt) + "\n" + SailstepJourney.verify(rt) + "\n" +
                HighstepJourney.verify(rt) + "\nFOOTFALL_JNI_PASS seed=142 launch=10 turn=10 facing=held"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
