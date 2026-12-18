package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.hypot

fun checkMobileInput() {
    checkResolvedTouchSnapshot()
    checkOddViewportDockEdge()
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


private fun checkOddViewportDockEdge() {
    data class Geometry(val width: Int, val fieldHeight: Int, val dockTop: Int, val density: Float)
    val cases = listOf(Geometry(455,630,379,2.625f), Geometry(1513,1485,1323,3.5f))
    val profile = ControlProfile()
    for (g in cases) {
        val free = playTouchHeight(g.fieldHeight, g.dockTop, g.density)
        check(free == g.dockTop)
        val radius = minOf(profile.sizeDp * g.density, g.width * .14f, free * .17f).toDouble()
        val input = MobileInput()
        input.configure(g.width.toDouble(), free.toDouble(), radius,
            mirrored = profile.mirrored, thumbTopFraction = profile.activationStart / 100.0,
            thumbSideFraction = profile.activationWidth / 100.0, deadZone = profile.deadZonePercent / 100.0,
            gain = profile.sensitivity / 100.0, fixed = profile.fixed)
        val seam = g.width * .5
        val bottom = free - 1.0
        check(!input.down(1, seam - .5, free.toDouble()) && !input.down(2, seam, free.toDouble()))
        check(input.snapshot() == MobileIntent())
        check(input.down(1, seam - .5, bottom) && input.down(2, seam, bottom))
        val planted = input.snapshot()
        check(planted.moveStick == StickPose(seam - .5,bottom,0.0,0.0,radius))
        check(planted.aimStick == StickPose(seam,bottom,0.0,0.0,radius))
        check(input.up(1) && input.up(2))
        check(input.snapshot() == MobileIntent())
    }
}

private fun checkResolvedTouchSnapshot() {
    val moving=StickPose(12.0,19.0,0.0,-8.0,9.0)
    val aim=StickPose(30.0,19.0,3.0,0.0,9.0)
    val touch=MobileIntent(moveStick=moving,aimStick=aim,aimActive=true,aimX=1.0,
        moveVerticalAxis=-.91,pinchScale=1.12)
    check(touch.withResolvedAxes(0.0,1.0,0.0,true,false,aim) === touch)
    val idle=MobileIntent()
    check(idle.withResolvedAxes(0.0,0.0,0.0,false,false,null) === idle)
    val signed=idle.withResolvedAxes(-0.0,0.0,0.0,false,false,null)
    check(signed !== idle && signed.moveAxis.toRawBits()==(-0.0).toRawBits())
    val a=Double.fromBits(0x7ff8000000000001L)
    val b=Double.fromBits(0x7ff8000000000002L)
    val unusual=idle.copy(aimX=a)
    check(unusual.withResolvedAxes(0.0,a,0.0,false,false,null) === unusual)
    check(unusual.withResolvedAxes(0.0,b,0.0,false,false,null).aimX.toRawBits()==b.toRawBits())
    val replacement=aim.copy()
    check(touch.withResolvedAxes(0.0,1.0,0.0,true,false,replacement).aimStick === replacement)
    val mixed=touch.withResolvedAxes(.42,-1.0,.2,true,true,null)
    check(mixed == touch.copy(moveAxis=.42,aimX=-1.0,aimY=.2,aimActive=true,mineRequested=true,aimStick=null))
    check(mixed.moveStick === moving && mixed.moveVerticalAxis==-.91 && mixed.pinchScale==1.12)
}
