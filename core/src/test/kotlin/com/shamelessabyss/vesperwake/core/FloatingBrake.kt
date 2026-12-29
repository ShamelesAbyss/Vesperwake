// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

internal fun checkFloatingBrake() {
    checkVerticalGrip()
    val sizes=listOf(360 to 824,824 to 360,894 to 904,904 to 894,1280 to 720)
    for((width,height) in sizes) for(mirror in listOf(false,true)) {
        val w=width.toDouble()
        val h=height.toDouble()
        val input=MobileInput()
        val r=minOf(w*.1,h*.1,70.0)
        val s=if(mirror)-1.0 else 1.0
        val x=if(mirror)w*.83 else w*.17
        val y=h*.78
        input.configure(w,h,r,mirrored=mirror,deadZone=.15,smoothMovement=true,followThumb=true)
        input.armMining(true,true)
        check(input.down(3,x,y) && input.down(7,w-x,y))
        input.move(7,w-x+s*r*.6,y-r*.8)
        val aim=input.snapshot()
        check(aim.mineRequested)
        // A resampled fast eastward throw followed by two corrections
        // at the upper bell. One frame beyond the rim must not eat .405.
        for(strength in listOf(1.42,1.0,.60,.405)) {
            input.move(3,x+s*r*strength,y)
            val p=input.snapshot()
            check(p.moveAxis*s>.20 && p.moveStick?.originX==x && p.aimStick==aim.aimStick)
        }
        input.move(3,x,y)
        check(input.snapshot().moveAxis==0.0)
        repeat(5) {
            input.move(3,x+s*r*.82,y-r)
            check(input.snapshot().moveVerticalAxis< -.70)
            input.move(3,x+s*r*.29,y)
            check(input.snapshot().moveAxis*s>.06 && input.snapshot().moveVerticalAxis==0.0)
        }
        for(i in 1..60) {
            input.move(3,x+s*i*r*.1,y)
            val p=input.snapshot()
            check(p.aimStick==aim.aimStick && p.aimActive && p.mineRequested)
            if(i>=10)check(abs(p.moveAxis-s)<1e-8)
        }
        // Brake and reverse after a six-radius overrun, without lifting.
        val stop=x+s*5*r
        input.move(3,stop,y)
        check(input.snapshot().moveAxis==0.0)
        input.move(3,stop+s*.04*r,y-r)
        check(input.snapshot().moveAxis==0.0 && input.snapshot().moveVerticalAxis< -.98)
        input.move(3,stop-s*r,y)
        check(input.snapshot().moveAxis*s< -.99)
        check(input.up(7) && input.snapshot().moveHeld && !input.snapshot().mineRequested)
        input.cancel()
        check(input.snapshot()==MobileIntent())
        input.configure(w,h,r,mirrored=mirror,followThumb=false)
        input.down(4,x,y)
        input.move(4,x+s*3*r,y)
        check(input.snapshot().moveStick?.originX==x)
    }
    println("THUMB_PASS ten cover, inner, landscape and mirrored holds with independent aim, vertical tremor, stop, reverse and cancel")
}

private fun checkVerticalGrip() {
    var cases=0
    for(mirror in listOf(false,true)) for(fixed in listOf(false,true))
        for(gain in listOf(.5,1.0,1.75)) for(threshold in listOf(40,60,90)) {
            val c=ControlProfile(stickJump=true, jumpThreshold=threshold, downThreshold=threshold)
            val p=MobileInput()
            p.configure(600.0,480.0,60.0,fixed=fixed,mirrored=mirror,gain=gain,followThumb=true)
            val v=VerticalGrip()
            val x=p.snapshot().moveStick?.originX ?: if(mirror)480.0 else 120.0
            val y=p.snapshot().moveStick?.originY ?: 360.0
            check(p.down(2,x,y))
            check(p.down(3,600-x,y))
            p.move(3,600-x,y-60.0)
            fun sample(dx:Double,dy:Double,ground:Boolean=true):MobileIntent {
                p.move(2,x+dx,y+dy)
                val s=p.snapshot()
                check(s.aimActive)
                v.sample(s,ground,c)
                return s
            }
            // Rust can land on a Camp span in a completely empty terrain cell.
            // Feed that same landing to the touch producer and simulation consumer.
            val deck=Sandbox(122L)
            val beamY=deck.y-4.0
            check(deck.tile(0,kotlin.math.floor(beamY+.76).toInt())==Tile.AIR)
            deck.applyAuthoritativeMotion(.5,beamY,0.0,false,true,42L,0L)
            sample(0.0,-60.0,deck.isGrounded)
            check(v.take(deck.isGrounded,c.stickJump))
            sample(0.0,0.0)
            deck.applyAuthoritativeMotion(.5,beamY,.1,false,false,43L,0L)
            sample(0.0,-60.0,deck.isGrounded)
            check(!deck.isGrounded && !v.take(true,true))
            deck.applyAuthoritativeMotion(.5,beamY,0.0,false,true,44L,0L)
            deck.tick()
            check(!deck.isGrounded)
            v.reset()
            sample(0.0,0.0)
            sample(48.0,-30.0)
            check(!v.take(true,true))
            sample(0.0,0.0)
            sample(0.0,-60.0)
            sample(0.0,0.0) // flick began and ended between two simulation ticks
            check(v.take(true,true) && !v.take(true,true))
            sample(0.0,-60.0,false)
            sample(0.0,-60.0,true)
            check(!v.take(true,true))
            sample(0.0,0.0)
            val up=sample(0.0,-60.0)
            check(!v.take(true,false) && !VerticalGrip.lowering(up,c))
            v.reset()
            v.sample(up,true,c.copy(stickJump=false))
            check(!v.take(true,true))
            // The air stroke must never turn into a delayed ground jump.
            fun lift() {
                v.sample(up.copy(moveVerticalAxis=0.0),false,c,true)
                v.sample(up,false,c,true)
            }
            lift()
            check(v.take(false,true,true))
            v.sample(up,false,c,true)
            check(!v.take(false,true,true))
            lift()
            check(!v.take(true,true))
            lift()
            check(!v.take(false,true,false))
            lift()
            check(!v.take(false,false,true))
            v.reset()
            v.sample(up,true,c)
            check(!v.take(false,true,true))
            v.reset()
            val down=sample(0.0,60.0)
            check(VerticalGrip.lowering(down,c))
            check(!VerticalGrip.lowering(down,c.copy(stickDown=false)))
            val onlyDown=c.copy(stickJump=false)
            v.sample(down,true,onlyDown)
            check(v.descending(onlyDown))
            v.sample(down.copy(moveVerticalAxis=(threshold-5)/100.0),true,onlyDown)
            check(v.descending(onlyDown))
            v.sample(down.copy(moveVerticalAxis=(threshold-15)/100.0),true,onlyDown)
            check(!v.descending(onlyDown))
            v.sample(up,true,c)
            check(v.take(true,true))
            val edge=up.copy(moveStick=StickPose(x,y,49.0,-40.0,60.0),moveVerticalAxis=-.61)
            v.sample(edge,false,c)
            v.sample(up,true,c)
            check(!v.take(true,true))
            check(VerticalGrip.lowering(down,c.copy(stickJump=false)))
            check(!v.take(true,true))
            sample(0.0,-60.0)
            v.reset()
            check(!v.take(true,true))
            cases++
        }
    println("VERTICAL_GRIP_PASS $cases cases with off-axis rejection, held aim, short upward flick, landing suppression and independent down")
}
