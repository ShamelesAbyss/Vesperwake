package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.hypot

fun checkMobileInput() {
    checkFloatingBrake()
    checkPinnedDrag()
    checkAureliaAim()
    checkSteadyTouch()
    checkSmartPick()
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

private fun checkAureliaAim(){
    checkDirectUseOwnership()
    val query=GrapplePreview.page((-40 shl 16) or (-90 and 65535))
    check(query==0x484bd8a6)
    check(GrapplePreview.page(100 shl 16)==0)
    check(GrapplePreview.page((101 shl 16) or 65535)==0)
    check(GrapplePreview.page(-101 and 65535)==0)
    val report=IntArray(28)
    check(GrapplePreview.read(query,report,9L)==null)
    report[0]=query;report[1]=-6;report[2]=2
    check(GrapplePreview.read(query,report,9L)==GrapplePreview(query,-6,2,9L))
    check(GrapplePreview.read(query+1,report,9L)==null)
    check(GrapplePreview.read(query,report.copyOf(27),9L)==null)

    val aim=WorldAimMemory()
    aim.pin(WorldPoint(-3.7,2.5),100)
    check(aim.target(2.5,3.0,false,900)?.column == -4)
    aim.steer(WorldPoint(2.0,-1.5),1000)
    check(aim.target(6.5,2.0,true,1600)==WorldPoint(8.5,.5))
    aim.release(1601)
    check(aim.target(7.5,2.0,true,2250)==WorldPoint(9.5,.5))
    check(aim.target(7.5,2.0,true,2251)==null)
    check(aim.target(7.5,2.0,false,2252)==null)

    val finger=WorldContact()
    check(finger.down(2,420f,120f,5))
    check(finger.project(2,400f,200f,-4.5,2.5,20f)==WorldPoint(-3.5,-3.5))
    check(finger.project(2,400f,200f,-3.5,2.5,20f)==WorldPoint(-2.5,-3.5))
    check(!finger.move(1,0f,0f,20f))
    check(!finger.up(1,6))
    check(finger.up(2,164))
    check(finger.down(3,11f,16f,200))
    check(!finger.up(3,360)) // no tap after a hold
    check(finger.down(3,11f,16f,365))
    check(finger.up(3,900,placeOnRelease=true))
    check(finger.down(31,50f,12f,901))
    check(!finger.down(4,25f,14f,902))
    check(!finger.up(4,910))
    check(!finger.down(2,40f,10f,920)) // still a pinch
    check(!finger.up(2,940) && !finger.up(31,950))
    check(finger.down(3,11f,16f,1000))
    check(finger.move(3,45f,16f,20f))
    check(!finger.up(3,1012)) // never convert a drag to a tap
    check(finger.down(0,50f,5f,1100))
    check(finger.project(3,50f,20f,0.0,0.0,20f)==WorldPoint(0.0,-.75))
    finger.cancel()
    check(!finger.up(0,1112))
}

/** Match the field's view-local coordinates after insets, including a
 * compact landscape pane and both portrait and rotated fold-sized panes. */
private fun checkSteadyTouch() {
    val views=listOf(Triple(320,520,20f),Triple(640,320,20f),Triple(1040,850,27f),
        Triple(1080,2424,67.2f),Triple(2424,1080,81f),
        Triple(2076,2152,81f),Triple(2152,2076,81f))
    for((width,height,u) in views){
        val mx=width/2f
        val my=height/2f
        val touch=WorldContact()
        val game=Sandbox.begin(17)
        repeat(40){game.tick()}
        val col=kotlin.math.floor(game.x).toInt()-1
        val floor=(0..20).first{game.tile(col,it)==Tile.MOSS}
        fun start(tx:Int,ty:Int,now:Long):WorldPoint {
            val px=mx+(tx+.5-game.x).toFloat()*u
            val py=my+(ty+.5-game.y).toFloat()*u
            check(px in 0f..width.toFloat() && py in 0f..height*.61f)
            check(touch.down(17,px,py,now,steady=true))
            return checkNotNull(touch.project(0,mx,my,game.x,game.y,u)).also {
                check(it.column==tx && it.row==ty)
            }
        }
        val point=start(col,floor,100)
        val px=touch.x
        val py=touch.y
        val startX=game.x
        val startY=game.y
        repeat(6){tick->
            game.tick(Input(move=-1))
            // MOVE packets repeat the world finger while the other thumb walks.
            check(!touch.move(2,0f,0f,u))
            check(touch.move(17,px+if(tick%2==0)u*.06f else 0f,py-.03f*u,u))
            check(touch.project(0,mx,my,game.x,game.y,u)===point)
        }
        check(WorldPoint.project(px,py,mx,my,game.x,game.y,u)?.column==col-1)
        // A slow swipe through the tap radius must retarget just like a
        // single MOVE, even if Android batches the last two samples.
        val last=mx-if(u>=67f)kotlin.math.floor(u*.2f) else .195f*u
        val end=if(u>=67f)last-1f else mx-.205f*u
        val expected=checkNotNull(WorldPoint.project(end,py,mx,my,game.x,game.y,u))
        check(expected.column==col)
        for(history in 0..2){
            val drag=WorldContact()
            check(drag.down(9,mx,py,100,steady=true,allowUse=history!=2))
            val old=checkNotNull(drag.project(0,mx,my,startX,startY,u))
            check(ToolRay.exact(game.x,game.y,old,true,game::tile)==ToolRay.Cell(col+1,floor))
            if(history!=0){
                check(drag.move(9,last,py,u))
                if(history==2)check(drag.project(0,mx,my,game.x,game.y,u)===old)
            }
            check(drag.move(9,end,py,u))
            val next=checkNotNull(drag.project(0,mx,my,game.x,game.y,u))
            check(next==expected){"$width x $height history $history targeted $next instead of $expected"}
            check(ToolRay.exact(game.x,game.y,next,true,game::tile)==ToolRay.Cell(col,floor))
            check(drag.move(9,end-.005f*u,py,u))
            check(drag.project(0,mx,my,game.x-.4,game.y,u)===next)
            check(drag.holdingUse(300)==(history!=2))
            check(!drag.up(9,310,placeOnRelease=true))
        }
        // A visible pin confers neither extra reach nor wall penetration.
        check(ToolRay.exact(game.x+8,game.y,point,true,game::tile)==null)
        check(ToolRay.exact(point.x+3,point.y,point,true){x,_->if(x==col+1 || x==col)Tile.STONE else Tile.AIR}==null)
        val cut=checkNotNull(ToolRay.exact(game.x,game.y,point,true,game::tile))
        check(cut==ToolRay.Cell(col,floor))
        check(game.workMine(cut.x,cut.y)==MineResult.MINED)
        check(!touch.up(17,350))
        check(game.count(Tile.MOSS)==1 && game.tile(col-1,floor)==Tile.MOSS)
        val build=start(col,floor-2,400)
        repeat(8){
            game.tick(Input(move=1))
            check(touch.project(0,mx,my,game.x,game.y,u)===build)
        }
        val target=checkNotNull(ToolRay.exact(game.x,game.y,build,false,game::tile))
        val memory=WorldAimMemory()
        memory.pin(build,400)
        check(touch.up(17,1500,placeOnRelease=true))
        memory.release(1500)
        check(memory.target(game.x,game.y,true,1501)===build)
        check(memory.target(game.x,game.y,true,2150)==null)
        check(game.place(target.x,target.y,Tile.MOSS))
        check(target==ToolRay.Cell(col,floor-2) && game.count(Tile.MOSS)==0)
        check(Sandbox.decode(game.encode()).tile(col,floor-2)==Tile.MOSS)

        for(offset in 0..3){
            check(touch.down(6,mx,my,100,steady=true))
            val held=checkNotNull(touch.project(offset,mx,my,-5.25,2.25,u))
            check(held.column== -6 && held.row==2-offset)
            check(touch.move(6,mx+u*.1f,my,u))
            check(touch.project(offset,mx,my,-4.0,1.25,u)===held)
            // A drag tracks the latest camera immediately, including small
            // subsequent movement. It can never become an extra tap on UP.
            for(step in listOf(.25f,.28f,1.5f)){
                val sx=mx+step*u
                check(touch.move(6,sx,my,u))
                val next=touch.project(offset,mx,my,-4.0,1.25,u)
                check(next==WorldPoint.project(sx,my-offset*u,mx,my,-4.0,1.25,u))
                check(touch.project(offset,mx,my,-3.0,1.25,u)===next)
            }
            check(!touch.up(6,154,true))
        }
        for(change in 0..2){
            check(touch.down(9,mx,my,200,steady=true))
            check(touch.project(0,mx,my,1.0,2.0,u)!=null)
            check(touch.project(0,if(change==0)mx+1 else mx,if(change==1)my+1 else my,
                1.0,2.0,if(change==2)u*1.2f else u)==null)
            check(!touch.anchored && !touch.up(9,215,true))
        }
        check(touch.down(9,mx,my,300,steady=true))
        check(touch.project(0,mx,my,1.0,2.0,u)!=null)
        check(!touch.down(22,mx+u,my,350))
        check(!touch.anchored && !touch.up(9,360,true) && !touch.up(22,361))
        check(touch.down(12,mx,my,365,steady=false))
        check(touch.project(0,mx,my,1.0,2.0,u)==WorldPoint(1.0,2.0))
        check(touch.project(0,mx,my,2.0,1.0,u)==WorldPoint(2.0,1.0))
        touch.cancel()
        check(!touch.up(12,375,true))
    }
    println("STEADY_TOUCH_PASS 7 layouts, walking mine, earned placement and reopen, 4 offsets, slow drag history, pinch and viewport reset")
}
