// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.WorldPoint
import java.util.concurrent.atomic.AtomicReference

/** Resolve a skill before the exploration cursor synthesizes aim from walking.
 * A deliberate pin, drag or lock owns its world point. A live aim stick owns
 * its signed axes. Walking by itself should never fire away from the boss. */
internal fun huntCastPoint(wild:IntArray?,axis:Boolean,point:WorldPoint?):WorldPoint? {
    if(point!=null || axis || wild==null || wild[14] !in 1..3) return point
    return WorldPoint(wild[2]/16.0,wild[3]/16.0)
}

internal fun guardCue(phase:Int,remaining:Int,rest:Int):Int =
    if(phase in 1..2 && rest==0 && remaining in 1..24) remaining else 0

/** Only transient UI data. A tap made on a lit return can never turn
 * into a weapon skill on the next windup, or vice versa. WLD1 revision
 * remains stable as the target and countdown move within a phase. */
internal class SkillTap(val verb:Int,val vector:Int,val generation:Long,road:WaterRoad) {
    val sid=road.session
    val kind=road.scenery?.skillKind ?: 0
    val revision=road.wild?.get(10) ?: 0
    private val boss=road.wild?.get(11) ?: 0
    private val phase=road.wild?.get(14) ?: 0
    private val remaining=road.wild?.get(15) ?: 0
    private val lit=road.scenery?.skillReady==true

    fun matches(road:WaterRoad):Boolean {
        val w=road.wild ?: return false
        if(road.session!=sid) return false
        return when(verb) {
            263 -> lit && w[10]==revision && w[11]==boss && w[14]==phase &&
                road.scenery?.skillKind==kind && road.scenery.skillReady &&
                ((phase==1 && kind in 1..6) || (phase==3 && kind in 7..11))
            // A conventional answer (86/87) changes phase 1 to 2. Guard
            // is still legal on this same tell until the moment of impact.
            262 -> w[11]==boss && phase in 1..2 && w[14] in phase..2 && w[15] in 1..remaining
            259 -> !road.duel
            else -> true
        }
    }
}

/** Guard and cast have independent touch targets. A second finger must
 * not swallow either command. Coalesce repeats before the next world beat. */
internal class SkillQueue {
    private val shield=AtomicReference<SkillTap?>()
    private val cast=AtomicReference<SkillTap?>()
    private val utility=AtomicReference<SkillTap?>()
    fun offer(tap:SkillTap) {
        when(tap.verb) {
            262 -> shield.set(tap)
            263 -> cast.set(tap)
            else -> utility.compareAndSet(null,tap)
        }
    }
    inline fun drain(send:(SkillTap)->Unit) {
        shield.getAndSet(null)?.let(send)
        cast.getAndSet(null)?.let(send)
        utility.getAndSet(null)?.let(send)
    }
    fun clear() { shield.set(null); cast.set(null); utility.set(null) }
}
