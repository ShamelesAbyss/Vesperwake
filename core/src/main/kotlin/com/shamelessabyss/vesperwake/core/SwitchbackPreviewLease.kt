package com.shamelessabyss.vesperwake.core

/**
 * One-shot handoff between the rendered three-Stone footprint and the world lane.
 * This owns no world and cannot place or spend anything by itself. Each Field owns one lease.
 */
class SwitchbackPreviewLease {
    data class Scope(val controls:Long,val mode:Long,val viewport:Long,val menu:Long,val aim:Long)
    data class Footprint(val x:Int,val y:Int,val direction:Int) {
        init { require(direction==1 || direction==-1) }
    }
    class Arm internal constructor()
    class Drawn internal constructor(val arm:Arm,val scope:Scope,val tick:Long,val footprint:Footprint)
    class Request internal constructor(val drawn:Drawn)
    sealed interface Use {
        data object NotArmed:Use
        data object Refused:Use
        data class Queued(val request:Request):Use
    }
    enum class Result { STALE_OR_MOVED, REJECTED, BUILT }

    private var armed:Arm?=null
    private var pending:Request?=null

    @Synchronized fun arm():Arm=Arm().also { armed=it; pending=null }
    @Synchronized fun clear() { armed=null; pending=null }
    @Synchronized fun forPreview():Arm?=armed
    @Synchronized fun isEngaged():Boolean=armed!=null || pending!=null
    @Synchronized fun pendingRequest():Request?=pending

    /** Call only for a ready footprint actually drawn in full inside its owning pane. */
    @Synchronized fun drawn(arm:Arm,scope:Scope,tick:Long,footprint:Footprint):Drawn? =
        if(armed===arm && tick>=0L) Drawn(arm,scope,tick,footprint) else null

    private fun valid(drawn:Drawn,scope:Scope,tick:Long):Boolean =
        drawn.scope==scope && tick>=drawn.tick && tick-drawn.tick<=MAX_DRAW_AGE

    // A missing stamp consumes this Use edge; it does not fall through to an ordinary pickaxe.
    @Synchronized fun take(scope:Scope,tick:Long,stamp:Drawn?):Use {
        if(pending!=null) return Use.Refused
        val open=armed ?:return Use.NotArmed
        if(stamp==null || stamp.arm!==open || !valid(stamp,scope,tick)) return Use.Refused
        armed=null
        return Use.Queued(Request(stamp).also { pending=it })
    }

    /** Only the world lane may call this. Both callbacks must be bounded. */
    @Synchronized fun commit(request:Request,scope:Scope,tick:Long,
        current:()->Footprint?,build:(Footprint)->Boolean):Result {
        if(pending!==request) return Result.STALE_OR_MOVED
        pending=null
        val draw=request.drawn
        if(!valid(draw,scope,tick) || current()!=draw.footprint) return Result.STALE_OR_MOVED
        return if(build(draw.footprint)) Result.BUILT else Result.REJECTED
    }

    companion object { const val MAX_DRAW_AGE=4L }
}
