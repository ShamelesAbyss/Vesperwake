package com.shamelessabyss.vesperwake
import com.shamelessabyss.vesperwake.core.*
import kotlin.math.floor

internal fun verifyHeldBuildWorkerCore() {
    val world=Sandbox.begin(FirstLightRoute.SEED)
    repeat(9){world.tick(Input(1))}
    val x=floor(world.x).toInt(); check(x==-2)
    for(row in 8..12) {
        val tile=if(row==8) Tile.MOSS else Tile.EARTH
        check(world.tile(x,row)==tile)
        val effort=world.requiredMiningTicks(tile)
        repeat(effort){i->
            world.tick()
            check(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine==ToolRay.Cell(x,row))
            check(world.workMine(x,row)==if(i==effort-1) MineResult.MINED else MineResult.WORKING)
        }
    }
    repeat(32){world.tick()}
    check(world.craft(Recipe.PRESS_STONE))
    val actor=HeldBuildWorker(world)
    val scope=HoldBuildAim.Scope(11,5,Tile.EARTH)
    check(!ControlProfile().holdBuildAim && ControlProfile(holdBuildAim=true).normalized().holdBuildAim)
    val before=world.encode()
    check(!actor.arm(false,scope,world.clockTicks,0.0,1.0,1.0))
    check(actor.offerUse(scope,world.clockTicks,null){error("default did not remain ordinary")} ==
        HeldBuildWorker.Submission.ORDINARY_USE)
    check(actor.arm(true,scope,world.clockTicks,0.0,1.0,1.0))
    val first=checkNotNull(actor.workerPreview(scope))
    check(first.status!=PlacementStatus.READY && world.encode().contentEquals(before))
    check(actor.offerUse(scope,world.clockTicks,first){error("unready queued")} == HeldBuildWorker.Submission.NOT_READY)
    check(actor.arm(true,scope,world.clockTicks,0.0,1.0,1.0))
    repeat(3) { step ->
        world.tick(Input(jump=step==0))
        check(actor.workerPreview(scope)?.status!=PlacementStatus.READY)
    }
    world.tick()
    val visible=checkNotNull(actor.workerPreview(scope))
    check(visible.status==PlacementStatus.READY && visible.target==HoldBuildAim.Target(x,12))
    val afterJump=world.encode()
    val changed=Sandbox.decode(afterJump)
    val competing=HeldBuildWorker(changed)
    check(competing.arm(true,scope,changed.clockTicks,0.0,1.0,1.0))
    val oldTarget=checkNotNull(competing.workerPreview(scope))
    var stale:HoldBuildAim.Request?=null
    check(competing.offerUse(scope,changed.clockTicks,oldTarget){stale=it;true} == HeldBuildWorker.Submission.QUEUED)
    check(changed.place(x,12,Tile.STONE))
    val redirected=ToolRay.trace(changed.x,changed.y,0.0,1.0,1.0,changed::tile).build
    check(redirected!=ToolRay.Cell(x,12))
    val afterStaleEdit=changed.encode()
    check(competing.commit(scope,checkNotNull(stale)){true}==HeldBuildWorker.Commit.StaleOrMoved)
    check(changed.encode().contentEquals(afterStaleEdit) && changed.count(Tile.EARTH)==2)

    var ticket:HoldBuildAim.Request?=null
    check(actor.offerUse(scope,world.clockTicks,visible){ticket=it;false} == HeldBuildWorker.Submission.QUEUE_FULL)
    check(actor.commit(scope,checkNotNull(ticket)){true}==HeldBuildWorker.Commit.StaleOrMoved && world.encode().contentEquals(afterJump))
    check(actor.arm(true,scope,world.clockTicks,0.0,1.0,1.0))
    val fresh=checkNotNull(actor.workerPreview(scope))
    check(actor.offerUse(scope,world.clockTicks,fresh){ticket=it;true} == HeldBuildWorker.Submission.QUEUED)
    check(actor.commit(scope,checkNotNull(ticket)){false}==HeldBuildWorker.Commit.StaleOrMoved &&
        world.encode().contentEquals(afterJump))
    check(actor.arm(true,scope,world.clockTicks,0.0,1.0,1.0))
    val deliberate=checkNotNull(actor.workerPreview(scope))
    check(actor.offerUse(scope,world.clockTicks,deliberate){ticket=it;true} == HeldBuildWorker.Submission.QUEUED)
    check(actor.offerUse(scope,world.clockTicks,deliberate){error("pending use queued twice")} ==
        HeldBuildWorker.Submission.NOT_READY)
    check(actor.commit(scope,checkNotNull(ticket)){true}==
        HeldBuildWorker.Commit.Checked(PlacementResult.Placed,HoldBuildAim.Target(x,12)))
    check(world.count(Tile.EARTH)==1 && world.tile(x,12)==Tile.EARTH)
    check(actor.commit(scope,checkNotNull(ticket)){true}==HeldBuildWorker.Commit.StaleOrMoved && world.count(Tile.EARTH)==1)
    val idle=Sandbox.decode(afterJump)
    val waiting=HeldBuildWorker(idle)
    check(waiting.arm(true,scope,idle.clockTicks,0.0,1.0,1.0))
    val old=checkNotNull(waiting.workerPreview(scope))
    repeat(301){idle.tick()}
    check(waiting.isLatched() && waiting.workerPreview(scope)!=null &&
        idle.count(Tile.EARTH)==2 && idle.terrainEpoch==0L)
    // A direction may outlast a quiet moment, but a stale rendered placement never authorizes Use.
    check(waiting.offerUse(scope,idle.clockTicks,old){error("stale frame queued")} ==
        HeldBuildWorker.Submission.NOT_READY)
    check(!waiting.isLatched() && idle.count(Tile.EARTH)==2)
    check(waiting.arm(true,scope,idle.clockTicks,0.0,1.0,1.0))
    waiting.invalidate()
    check(waiting.workerPreview(scope)==null && waiting.offerUse(scope,idle.clockTicks,null) {false} ==
        HeldBuildWorker.Submission.ORDINARY_USE)
    verifyFloatingCursor()
    verifyHeldCell()
    println("HELD_BUILD_WORKER_SEED6_HOST_PASS: no pre-jump READY, first ready tick 4, one exact placement, no redirects")
}

private fun verifyFloatingCursor() {
    var cases=0
    for((width,height) in listOf(320 to 520,640 to 320,1080 to 2424,2076 to 2152,2152 to 2076))
        for(mirror in listOf(false,true)) {
            val w=width.toDouble()
            val h=height.toDouble()
            val unit=minOf(w,h)/20
            val pad=MobileInput()
            pad.configure(w,h,unit,mirrored=mirror)
            val left=if(mirror).8*w else .2*w
            check(pad.down(0,left,.8*h) && pad.move(0,left-unit*.75,.8*h))
            check(pad.down(1,w-left,.8*h))
            var distance=0.0
            for(fraction in listOf(.2,.33,.5,.72,1.0)){
                check(pad.move(1,w-left+unit*fraction,.8*h))
                val input=pad.snapshot()
                check(input.moveAxis<0 && input.aimActive)
                val pin=checkNotNull(FloatingAim.lower(input,-5.5,7.25))
                check(pin.x+5.5>distance && pin.y==7.25)
                distance=pin.x+5.5
                check(kotlin.math.abs(distance-fraction*ToolRay.MAX_RANGE)<1e-6)
                cases++
            }
            check(pad.up(1) && FloatingAim.lower(pad.snapshot(),-5.5,7.25)==null)

            // Direct aiming stays attached to the world after the first drag
            // when a moving thumb replays the other pointer with tiny jitter.
            val finger=WorldContact()
            val mx=width*.5f
            val my=height*.5f
            val size=unit.toFloat()
            check(finger.down(13,mx,my,100,steady=true,allowUse=false))
            check(finger.project(0,mx,my,-5.5,7.25,size)!=null)
            check(finger.move(13,mx+size*.5f,my,size))
            val fixed=checkNotNull(finger.project(0,mx,my,-5.5,7.25,size))
            repeat(30) {
                val dx=if(it%2==0).506f else .494f
                check(finger.move(13,mx+size*dx,my,size))
                check(finger.project(0,mx,my,-5.5+it*.1,7.25,size)===fixed)
            }
            check(!finger.up(13,240,true))
            pad.configure(w,h,unit,mirrored=mirror,fixed=true)
            check(pad.snapshot().aimStick!=null && FloatingAim.activeStick(pad.snapshot(),false)==null)
            val button=UseContact()
            val side=(unit*2).toInt()
            val px=side*.75f
            val py=side*.25f
            button.begin(21,px,py)
            check(button.move(21,px,py,side,side) && button.dx==0f && button.dy==0f)
            check(!button.move(31,0f,0f,side,side) && !button.release(31))
            check(button.move(21,px+side*.25f,py,side,side) && button.dx==.5f && button.dy==0f)
            check(button.release(21) && !button.release(21) && !button.move(31,px,py,side,side))
            val knob=FloatingAim()
            knob.begin(fixed)
            check(knob.absolute && knob.steer(0f,0f,15,100,true)==null)
            check(knob.steer(.1501f,0f,15,100,true)===fixed)
            val half=checkNotNull(knob.steer(.575f,0f,15,100,true))
            check(kotlin.math.abs(half.x-fixed.x-1)<.00001 && half.y==fixed.y)
            repeat(10){check(knob.steer(.575f,.001f,15,100,true)===half)}
            val fine=checkNotNull(knob.steer(.575f,.025f,15,100,true))
            check(fine.y>half.y && fine.y-half.y<.05)
            check(knob.steer(0f,0f,15,100,true)==null)
            knob.begin(null)
            check(!knob.absolute)
            val smart=checkNotNull(knob.steer(0f,-.5f,15,100,false))
            check(smart==WorldPoint(0.0,-ToolRay.MAX_RANGE*.5))
            check(knob.steer(Float.NaN,.2f,15,100,true)==null)
        }
    println("FLOATING_AIM_PASS $cases stick distances, mirrored movement, manual pin nudges, angular adjustment and post-drag jitter")
}

private fun verifyHeldCell() {
    val game=Sandbox.begin(17)
    repeat(40){game.tick()}
    val x=floor(game.x).toInt()
    val y=floor(game.y).toInt()
    val pin=WorldPoint(x-.5,y-.5)
    val scope=HoldBuildAim.Scope(31,4,Tile.EARTH)
    fun arm(world:Sandbox,p:WorldPoint=pin):HeldBuildWorker {
        val grip=HeldBuildWorker(world)
        val action=checkNotNull(MobileIntent().directTap(p,world.x,world.y))
        check(grip.arm(true,scope,world.clockTicks,action.aimX,action.aimY,.65,p))
        return grip
    }
    val empty=arm(game)
    val absent=checkNotNull(empty.workerPreview(scope))
    check(absent.status==PlacementStatus.NO_STOCK && absent.stamp.ready==null)
    check(empty.offerUse(scope,game.clockTicks,absent){error("no stock")}==HeldBuildWorker.Submission.NOT_READY)
    for(row in y+1..y+3){
        val tile=game.tile(x-1,row)
        val effort=game.requiredMiningTicks(tile)
        repeat(effort){i->
            game.tick()
            check(game.workMine(x-1,row)==if(i==effort-1)MineResult.MINED else MineResult.WORKING)
        }
    }
    check(game.count(Tile.EARTH)==2)
    val body=arm(game,WorldPoint(x+.5,y-.5))
    check(body.workerPreview(scope)?.status==PlacementStatus.BODY_OVERLAP)
    val far=arm(game,WorldPoint(x+6.5,y-.5))
    check(far.workerPreview(scope)?.target==null)
    val earned=game.encode()
    val grip=arm(game)
    val exact=HoldBuildAim.Target(pin.column,pin.row)
    repeat(5){
        game.tick(Input(move=1))
        check(grip.workerPreview(scope)?.target==exact)
    }
    var ticket:HoldBuildAim.Request?=null
    val shown=checkNotNull(grip.workerPreview(scope))
    check(grip.offerUse(scope,game.clockTicks,shown){ticket=it;true}==HeldBuildWorker.Submission.QUEUED)
    check(grip.commit(scope,checkNotNull(ticket)){true}==HeldBuildWorker.Commit.Checked(PlacementResult.Placed,exact))
    val reopened=Sandbox.decode(game.encode())
    check(reopened.tile(exact.x,exact.y)==Tile.EARTH && reopened.count(Tile.EARTH)==1)

    // A new foreground block between the hero and held cell must not
    // redirect a placement to the nearer face or consume another block.
    val changed=Sandbox.decode(earned)
    val blocked=arm(changed,WorldPoint(x+3.5,y+.5))
    val old=checkNotNull(blocked.workerPreview(scope))
    check(blocked.offerUse(scope,changed.clockTicks,old){ticket=it;true}==HeldBuildWorker.Submission.QUEUED)
    check(changed.place(x+2,y,Tile.EARTH))
    val before=changed.encode()
    check(blocked.commit(scope,checkNotNull(ticket)){true}==HeldBuildWorker.Commit.StaleOrMoved)
    check(changed.encode().contentEquals(before))
    println("HELD_CELL_PASS earned exact tile through movement and reopen, empty stock, body, range and changed geometry")
}
