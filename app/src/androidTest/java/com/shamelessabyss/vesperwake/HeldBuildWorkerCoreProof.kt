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
    check(actor.commit(scope,checkNotNull(ticket)){true}==HeldBuildWorker.Commit.Checked(PlacementResult.Placed))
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
    println("HELD_BUILD_WORKER_SEED6_HOST_PASS: no pre-jump READY, first ready tick 4, one exact placement, no redirects")
}
