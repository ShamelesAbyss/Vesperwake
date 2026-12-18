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
    class Request internal constructor(val drawn:Drawn,val admittedTick:Long,
        internal val missedUnpublishedPoll:Boolean)
    sealed interface Use {
        data object NotArmed:Use
        data object Refused:Use
        data class Queued(val request:Request):Use
    }
    enum class Result { STALE_OR_MOVED, REJECTED, BUILT }

    private var armed:Arm?=null
    private var pending:Request?=null
    private var emptyPollTick=-1L
    private var emptyPollScope:Scope?=null
    @Volatile private var engaged=false
    @Volatile private var heldAim=Long.MIN_VALUE

    @Synchronized fun arm():Arm=Arm().also {
        armed=it; pending=null; clearPoll(); heldAim=Long.MIN_VALUE; engaged=true
    }
    @Synchronized fun clear() {
        armed=null; pending=null; clearPoll(); heldAim=Long.MIN_VALUE; engaged=false
    }
    private fun clearPoll() { emptyPollTick=-1L; emptyPollScope=null }
    @Synchronized fun forPreview():Arm?=armed
    fun isEngaged():Boolean=engaged
    // A still-held aim cannot turn the same construction gesture into automatic mining.
    fun blocksOrdinary(aim:Long):Boolean=engaged || (heldAim!=Long.MIN_VALUE && heldAim==aim)
    /** Called at the actual post-tick queue poll, not at model-tick entry or frame publication. */
    @Synchronized fun pollWorker(tick:Long,currentScope:()->Scope):Request? {
        val queued=pending
        if(queued==null && armed!=null) {
            emptyPollTick=tick
            emptyPollScope=currentScope()
        }
        return queued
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
        val missedUnpublishedPoll=emptyPollScope==scope && emptyPollTick>=tick && emptyPollTick-tick==1L
        armed=null
        clearPoll()
        heldAim=scope.aim
        return Use.Queued(Request(stamp,tick,missedUnpublishedPoll).also { pending=it })
    }

    /** Only the world lane may call this. Both callbacks must be bounded. */
    @Synchronized fun commit(request:Request,scope:Scope,tick:Long,
        current:()->Footprint?,build:(Footprint)->Boolean):Result {
        if(pending!==request) return Result.STALE_OR_MOVED
        pending=null
        val draw=request.drawn
        try {
            // UI admission uses the displayed frame tick. If that same arm
            // already missed an empty poll one unpublished tick ahead, its next
            // opportunity is +2, not +1. Never extend time for a queued poll.
            val ticksSinceAdmission=if(tick>=request.admittedTick) tick-request.admittedTick else -1L
            val firstHandoff=ticksSinceAdmission==1L ||
                (ticksSinceAdmission==2L && request.missedUnpublishedPoll)
            val eligible=ticksSinceAdmission>=0L && draw.scope==scope &&
                (valid(draw,scope,tick) || firstHandoff)
            if(!eligible || current()!=draw.footprint) return Result.STALE_OR_MOVED
            return if(build(draw.footprint)) Result.BUILT else Result.REJECTED
        } finally {
            engaged=armed!=null || pending!=null
        }
    }

    companion object { const val MAX_DRAW_AGE=4L }
}
