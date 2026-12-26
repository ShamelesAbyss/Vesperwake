package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PlacementResult
import com.shamelessabyss.vesperwake.core.PlacementStatus
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.ToolRay
import com.shamelessabyss.vesperwake.core.WorldPoint

/** One owned Field world. Sandbox is touched only from the simulation/storage lane. */
internal class HeldBuildWorker(private val world:Sandbox,private val lease:HoldBuildAim=HoldBuildAim()) {
    class Preview internal constructor(internal val stamp:HoldBuildAim.Preview,
        val target:HoldBuildAim.Target?,val status:PlacementStatus?)
    enum class Submission { ORDINARY_USE, QUEUED, NOT_READY, QUEUE_FULL }
    sealed interface Commit {
        data object StaleOrMoved:Commit
        data class Checked(val receipt:PlacementResult,val target:HoldBuildAim.Target?=null):Commit
    }

    /** UI receives active tick from immutable worker frame, not world directly. */
    fun arm(enabled:Boolean,scope:HoldBuildAim.Scope,tick:Long,x:Double,y:Double,strength:Double,pin:WorldPoint?=null):Boolean =
        lease.arm(enabled,scope,tick,x,y,strength,pin)
    fun invalidate()=lease.invalidate()
    fun isLatched():Boolean=lease.isLatched()
    fun shows(preview:Preview,scope:HoldBuildAim.Scope,tick:Long):Boolean =
        lease.forPreview(scope,tick)===preview.stamp.aim

    private fun ray(aim:HoldBuildAim.Aim):HoldBuildAim.Target? {
        val cell=if(aim.pin!=null) ToolRay.exact(world.x,world.y,aim.pin,false,world::tile)
            else ToolRay.trace(world.x,world.y,aim.x,aim.y,aim.strength,world::tile).build
        return cell?.let { HoldBuildAim.Target(it.x,it.y) }
    }

    fun workerPreview(scope:HoldBuildAim.Scope):Preview? {
        val aim=lease.forPreview(scope,world.clockTicks) ?: return null
        val target=ray(aim)
        val status=target?.let { world.placementCheck(it.x,it.y,scope.material) }
        return Preview(HoldBuildAim.Preview(aim,world.clockTicks,target.takeIf { status==PlacementStatus.READY }),
            target,status)
    }

    /** Exactly one explicit Use edge. Only ORDINARY_USE permits old control path. */
    fun offerUse(scope:HoldBuildAim.Scope,frameTick:Long,preview:Preview?,
                 offer:(HoldBuildAim.Request)->Boolean):Submission = when(
        val candidate=lease.takeForUse(scope,frameTick,preview?.stamp)
    ) {
        HoldBuildAim.Use.NotLatched->Submission.ORDINARY_USE
        HoldBuildAim.Use.Refused->Submission.NOT_READY
        is HoldBuildAim.Use.Queued -> if(offer(candidate.request)) Submission.QUEUED else {
            lease.discard(candidate.request)
            Submission.QUEUE_FULL
        }
    }

    /** Same world lane, exact stamped cell or no placement, even if another cell is ready. */
    fun commit(scope:HoldBuildAim.Scope,request:HoldBuildAim.Request,stillOwned:()->Boolean):Commit {
        var result:PlacementResult?=null
        var placedTarget:HoldBuildAim.Target?=null
        lease.commit(request,scope,world.clockTicks,{ aim ->
            if(!stillOwned()) null else ray(aim)
        },{ target ->
            if(!stillOwned()) false else {
                // Rechecks actual rules (stock, reach, body, terrain and journal); cannot redirect.
                val receipt=world.placeWithResult(target.x,target.y,scope.material)
                result=receipt
                if(receipt===PlacementResult.Placed) placedTarget=target
                receipt===PlacementResult.Placed
            }
        })
        return result?.let { Commit.Checked(it,placedTarget) } ?: Commit.StaleOrMoved
    }
}
