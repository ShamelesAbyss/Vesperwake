package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorldPoint
import kotlin.math.abs
import kotlin.math.hypot

/** Optional short-lived build input lease. No toolbar, world, persistence or placement writes. */
internal class HoldBuildAim {
    data class Scope(val generation:Long,val modeRevision:Long,val material:Tile)
    class Aim internal constructor(val scope:Scope,val x:Double,val y:Double,val strength:Double,
                                   internal val began:Long,val pin:WorldPoint?=null)
    data class Target(val x:Int,val y:Int)
    data class Preview(val aim:Aim,val tick:Long,val ready:Target?)
    class Request internal constructor(val aim:Aim,val target:Target,val previewTick:Long)
    sealed interface Use {
        data object NotLatched:Use
        data object Refused:Use
        data class Queued(val request:Request):Use
    }
    private var latched:Aim?=null
    private var pending:Request?=null

    @Synchronized fun arm(enabled:Boolean,scope:Scope,tick:Long,x:Double,y:Double,strength:Double,pin:WorldPoint?=null):Boolean {
        if(!enabled || (scope.material!=Tile.EARTH && scope.material!=Tile.STONE) || tick<0L ||
            !x.isFinite() || !y.isFinite() || abs(x)>1.0 || abs(y)>1.0 ||
            !strength.isFinite() || strength !in 0.0..1.0) return false
        val magnitude=hypot(x,y)
        if(magnitude<.001 || strength==0.0) return false
        if(pin!=null && (!pin.x.isFinite() || !pin.y.isFinite()))return false
        pending=null
        latched=Aim(scope,x/magnitude,y/magnitude,strength,tick,pin)
        return true
    }
    @Synchronized fun invalidate() { latched=null; pending=null }
    @Synchronized fun isLatched():Boolean=latched!=null

    /** The worker checks the held bearing or explicit pin from the current player pose. */
    @Synchronized fun forPreview(scope:Scope,tick:Long):Aim? =
        latched?.takeIf { valid(it,scope,tick) }

    /** Only explicit new Use edge. Refused means consume input, not ordinary placement. */
    @Synchronized fun takeForUse(scope:Scope,tick:Long,preview:Preview?):Use {
        val aim=latched ?: return if(pending==null) Use.NotLatched else Use.Refused
        latched=null
        val target=preview?.ready
        if(!valid(aim,scope,tick) || preview==null || preview.aim!==aim ||
            preview.tick<aim.began || tick<preview.tick || tick-preview.tick>MAX_PREVIEW_AGE ||
            target==null) return Use.Refused
        val request=Request(aim,target,preview.tick)
        pending=request
        return Use.Queued(request)
    }

    /** Worker attempt only. The two callbacks are bounded and simulation-lane only. */
    @Synchronized fun commit(request:Request,scope:Scope,tick:Long,
        liveReady:(Aim)->Target?,place:(Target)->Boolean):Boolean {
        if(pending!==request) return false
        pending=null
        if(!valid(request.aim,scope,tick) || tick<request.previewTick ||
            tick-request.previewTick>MAX_PREVIEW_AGE || liveReady(request.aim)!=request.target) return false
        return place(request.target)
    }
    @Synchronized fun discard(request:Request) { if(pending===request) pending=null }

    private fun valid(aim:Aim,scope:Scope,tick:Long):Boolean =
        scope==aim.scope && tick>=aim.began

    companion object {
        internal const val MAX_PREVIEW_AGE=4L
    }
}
