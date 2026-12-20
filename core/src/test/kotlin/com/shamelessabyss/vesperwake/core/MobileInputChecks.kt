package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.hypot

fun checkMobileInput() {
    checkPinnedDrag()
    val input=MobileInput()
    input.configure(400.0,300.0,50.0)
    check(input.down(1,1.0,1.0) && input.down(3,399.0,1.0))
    check(input.snapshot().moveStick?.originX==1.0 && input.snapshot().aimStick?.originX==399.0)
    input.up(1); input.up(3)
    check(input.down(1,200.0,0.0) && input.snapshot().aimStick?.originX==200.0)
    input.up(1)
    check(input.down(8,60.0,222.0) && input.down(2,334.0,226.0))
    val idle=input.snapshot()
    check(idle.moveAxis==0.0 && idle.moveStick?.originX==60.0 && idle.aimStick?.originY==226.0 && !idle.aimActive && !idle.mineRequested)
    check(!input.down(8,100.0,250.0) && !input.down(11,90.0,240.0))
    input.move(8,68.5,222.0); check(input.snapshot().moveAxis==0.0)
    input.move(8,85.0,222.0); input.move(2,320.0,205.0)
    val two=input.snapshot()
    check(two.moveAxis in .35.. .42 && two.aimActive)
    check(abs(hypot(two.aimX,two.aimY)-1.0)<1e-12 && two.aimX<0 && two.aimY<0)
    check(!two.mineRequested)
    input.move(8,250.0,222.0); input.move(2,50.0,226.0)
    val crossed=input.snapshot()
    check(crossed.moveAxis>0.0 && crossed.aimActive && crossed.aimX<0.0)
    input.move(8,85.0,222.0); input.move(2,320.0,205.0)
    input.armMining(true); check(!input.snapshot().mineRequested)
    input.setMineHeld(true); check(input.snapshot().mineRequested)
    check(input.downSpare(1,120.0,60.0) && input.downSpare(3,160.0,60.0) && !input.downSpare(4,170.0,60.0))
    input.move(3,300.0,60.0)
    check(input.snapshot().pinchScale==1.6 && input.snapshot().aimActive)
    input.up(2)
    check(input.snapshot().moveStick!=null && !input.snapshot().aimActive && !input.snapshot().mineRequested)
    input.up(3)
    check(input.snapshot().pinchScale==1.0)
    input.move(8,399.0,222.0)
    check(input.snapshot().moveAxis==1.0 && input.snapshot().moveStick?.dx==50.0)
    input.cancel(); check(input.snapshot()==MobileIntent())
    check(input.down(2,335.0,226.0)); input.move(2,380.0,226.0); input.setMineHeld(true)
    check(input.snapshot().aimActive && !input.snapshot().mineRequested)
    input.configure(600.0,340.0,60.0,true,deadZone=.25,gain=1.7)
    check(input.snapshot()==MobileIntent())
    check(input.down(2,500.0,250.0)); input.move(2,540.0,250.0)
    check(input.snapshot().moveAxis>0.9 && input.snapshot().aimStick==null)
    check(!input.move(2,Double.NaN,250.0) && !input.down(-1,500.0,280.0))

    val unusual=ControlProfile(sizeDp=0,opacity=200,deadZonePercent=2,sensitivity=800,activationStart=-1,activationWidth=100).normalized()
    check(unusual.sizeDp==34 && unusual.opacity==100 && unusual.deadZonePercent==5 && unusual.sensitivity==175)
    check(unusual.activationStart==42 && unusual.activationWidth==48 && !unusual.pinch && unusual.autoMine && !unusual.autoHop)
    check(ControlProfile().autoMine && !ControlProfile(autoMine=false).autoMine)
    input.configure(400.0,300.0,50.0,fixed=true)
    val anchor=checkNotNull(input.snapshot().moveStick)
    check(input.snapshot().moveAxis==0.0 && !input.snapshot().aimActive)
    check(!input.down(9,5.0,299.0))
    check(input.down(9,anchor.originX,anchor.originY))
    input.move(9,anchor.originX+20.0,anchor.originY)
    check(input.snapshot().moveAxis in .24.. .29)
    input.cancel(); check(input.snapshot().moveAxis==0.0 && input.snapshot().moveStick!=null)
    val a=Sandbox.begin(237019); val b=Sandbox.begin(237019); val c=Sandbox.begin(237019)
    repeat(40) { a.tick(); b.tick(); c.tick() }
    val x=a.x
    repeat(7) { a.tick(Input(moveAxis=.40)); b.tick(Input(move=1)); c.tick(Input(moveAxis=Double.NaN)) }
    check(abs((a.x-x)-.308)<1e-10 && abs((b.x-x)-.77)<1e-10 && c.x==x)
    check(Sandbox.decode(a.encode()).x==a.x)
    println("Mobile input: full-half floating roles, stable crossing, dead zones, explicit tool gating, pinch, reset and analog speed passed")
}

private fun checkPinnedDrag() {
    val separate=ControlProfile(wideStart=73,wideWidth=38).normalized()
    check(separate.top(true)==73 && separate.side(true)==38)
    check(separate.top(false)==61 && separate.side(false)==42)
    check(ControlProfile(wideStart=0).top(true)==61)
    val pads=MobileInput()
    for((w,h) in listOf(350.0 to 630.0,820.0 to 245.0,1080.0 to 1450.0)) {
        for(mirror in listOf(false,true)) {
            val radius=minOf(w*.14,h*.17,66.0)
            pads.configure(w,h,radius,mirrored=mirror,fixed=true,dragAnywhere=true,smoothMovement=true)
            pads.armMining(true,true)
            val idle=pads.snapshot()
            val move=checkNotNull(idle.moveStick)
            val aim=checkNotNull(idle.aimStick)
            for(grip in listOf(move,aim)){
                check(grip.originX in grip.radius*1.16..w-grip.radius*1.16)
                check(grip.originY in grip.radius*1.16..h-grip.radius*1.16)
            }
            val x=if(mirror) w*.9 else w*.1
            check(pads.down(3,x,h*.31) && pads.down(14,w-x,h*.15))
            check(!pads.snapshot().aimActive && !pads.snapshot().mineRequested)
            check(!pads.down(19,x,h*.44))
            check(pads.move(14,w-x,h*.15+2*radius))
            check(pads.move(3,x+radius*.19,h*.31))
            check(pads.snapshot().moveAxis==0.0)
            check(pads.move(3,x+radius*2,h*.31))
            val both=pads.snapshot()
            check(both.moveHeld && both.aimHeld && both.mineRequested && both.moveAxis==1.0)
            check(both.moveStick==move.copy(dx=radius))
            check(both.aimStick==aim.copy(dy=radius))
            check(pads.up(3) && pads.snapshot().moveStick==move && pads.snapshot().mineRequested)
            pads.cancel()
            check(!pads.move(14,x,h*.1) && pads.snapshot()==idle)
        }
    }
}

fun main()=checkMobileInput()
