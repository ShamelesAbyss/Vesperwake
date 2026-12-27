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
    class Request internal constructor(val drawn:Drawn,val admittedTick:Long)
    sealed interface Use {
        data object NotArmed:Use
        data object Refused:Use
        data class Queued(val request:Request):Use
    }
    enum class Result { STALE_OR_MOVED, REJECTED, BUILT }

    private var armed:Arm?=null
    private var pending:Request?=null
    // Last real input poll for this arm. During catch-up the world may
    // already have polled a tick the presentation thread has not published.
    private var lastPoll=-1L
    @Volatile private var engaged=false
    @Volatile private var heldAim=Long.MIN_VALUE

    @Synchronized fun arm():Arm=Arm().also { armed=it; pending=null; lastPoll=-1L; heldAim=Long.MIN_VALUE; engaged=true }
    @Synchronized fun clear() { armed=null; pending=null; lastPoll=-1L; heldAim=Long.MIN_VALUE; engaged=false }
    @Synchronized fun forPreview():Arm?=armed
    fun isEngaged():Boolean=engaged
    // A still-held aim cannot turn the same construction gesture into automatic mining.
    fun blocksOrdinary(aim:Long):Boolean=engaged || (heldAim!=Long.MIN_VALUE && heldAim==aim)
    /** Serialize the simulation's once-per-tick poll with touch admission.
     * A queued request keeps its original deadline even if polled again. */
    @Synchronized fun poll(tick:Long):Request? {
        if(armed!=null)lastPoll=tick
        return pending
    }

    /** Call only for a ready footprint actually drawn in full inside its owning pane. */
    @Synchronized fun drawn(arm:Arm,scope:Scope,tick:Long,footprint:Footprint):Drawn? =
        if(armed===arm && tick>=0L) Drawn(arm,scope,tick,footprint) else null

    private fun valid(drawn:Drawn,scope:Scope,tick:Long):Boolean =
        drawn.scope==scope && tick>=drawn.tick && tick-drawn.tick<=MAX_DRAW_AGE

    // A missing stamp consumes this Use edge; it does not fall through to an ordinary pickaxe.
    @Synchronized fun take(scope:Scope,tick:Long,stamp:Drawn?):Use {
        if(pending!=null) return Use.Refused
        val open=armed ?:return if(blocksOrdinary(scope.aim)) Use.Refused else Use.NotArmed
        if(stamp==null || stamp.arm!==open || !valid(stamp,scope,tick)) return Use.Refused
        // A tap after the world already checked tick N first gets a turn
        // at N+1. The draw must still be valid on both clocks at admission.
        val admitted=maxOf(tick,lastPoll)
        if(!valid(stamp,scope,admitted))return Use.Refused
        armed=null
        heldAim=scope.aim
        return Use.Queued(Request(stamp,admitted).also { pending=it })
    }

    /** Only the world lane may call this. Both callbacks must be bounded. */
    @Synchronized fun commit(request:Request,scope:Scope,tick:Long,
        current:()->Footprint?,build:(Footprint)->Boolean):Result {
        if(pending!==request) return Result.STALE_OR_MOVED
        pending=null
        val draw=request.drawn
        try {
            // The world advances before processing a queued Use. An input
            // admitted on the last valid draw tick may still commit on the very
            // next tick, but an old queued input must never gain an open window.
            val nextWorldTick=tick>=request.admittedTick && tick-request.admittedTick==1L
            val eligible=tick>=request.admittedTick && draw.scope==scope &&
                (valid(draw,scope,tick) || nextWorldTick)
            if(!eligible || current()!=draw.footprint) return Result.STALE_OR_MOVED
            return if(build(draw.footprint)) Result.BUILT else Result.REJECTED
        } finally {
            engaged=armed!=null || pending!=null
        }
    }

    companion object { const val MAX_DRAW_AGE=4L }
}
