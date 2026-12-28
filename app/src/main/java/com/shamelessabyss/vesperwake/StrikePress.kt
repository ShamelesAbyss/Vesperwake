// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Contact lifetime only. The worker can see the same physical press first as
 * a held stick and then as a release packet. A release must never fire twice. */
internal class StrikePress {
    var onDown=false
    @Volatile var steered=false
    @Volatile private var cancelled=false
    private var used=false // world lane only
    fun cancel() { cancelled=true }
    fun accepted() { used=true }
    fun freshDirection()=steered && !cancelled && !onDown && !used
    fun allows(release:Boolean, repeat:Boolean)=!cancelled && (!used || !release && repeat)
}

/** LEV1 provides both clocks. A field tap in the final six ticks of recovery
 * may wait for the same swing to finish. A later phase, terrain edit, target
 * change or another accepted attack invalidates it. No damage is predicted. */
internal class StrikeWindow(
    private val issued:Long, private val session:Long, private val strikeNumber:Int,
    private val terrain:Long, private val remaining:Int
) {
    fun currentDirection(now:Long)=remaining==0 && now-issued in 0L..2L
    fun valid(now:Long,liveSession:Long,currentStrike:Int,liveTerrain:Long):Boolean =
        session>0 && session==liveSession && strikeNumber==currentStrike && terrain==liveTerrain &&
            now-issued in 0L..8L
    // LEV1 is published once per displayed frame. During catch-up this
    // same tap may run on two or more ticks before another publication.
    // Sample Rust again only if the stale clock could keep a tap waiting.
    inline fun recoveryBeforeStep(tick:Long,shownTick:Long,shown:Int,read:()->Int):Int =
        if(tick>shownTick && remaining in 2..6 && shown in 2..remaining) read() else shown

    fun waitForRecovery(now:Long,left:Int):Boolean =
        remaining in 2..6 && left in 2..remaining && now-issued in 0L until remaining.toLong()
}

/** Token for the encounter visible when the player aimed. Combat phases
 * change within one hunt. Losing that hunt, switching opponents or opening
 * a new session retires the token even if the same boss appears again. */
internal class AimEncounter(initial:WaterRoad?) {
    private val session=initial?.session
    private val boss=if(initial?.duel==true)initial.wild?.get(11) else null
    fun matches(road:WaterRoad?)=if(boss==null) road?.duel!=true else
        road?.duel==true && session==road.session && boss==road.wild?.get(11)
    fun admits(shown:AimEncounter,road:WaterRoad?)=this===shown && matches(road)
}
