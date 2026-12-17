package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.floor

fun checkLightKept() {
    val base=Sandbox.begin(4)
    val x=(-30..30).first { col -> (4..12).any { y -> (col-2..col+1).all { base.tile(it,y)==Tile.MOSS } } }
    val sy=(4..12).first { y -> (x-2..x+1).all { base.tile(it,y)==Tile.MOSS } }
    val campY=sy-1; val lampY=sy-2
    fun ready(lumen:Int=1):Sandbox {
        // A transplanted grounded pose and staged supplies keep this test about the return loop.
        val raw=base.encode()
        val b=ByteBuffer.wrap(raw).putDouble(16,x-1.5).putDouble(24,sy-.72)
            .putInt(41,1).putInt(49,1).putInt(53,lumen)
        b.putInt(raw.size-4,CRC32().apply{update(raw,0,raw.size-4)}.value.toInt())
        val w=Sandbox.decode(raw)
        check(w.buildCamp(x,campY))
        check(w.place(x,lampY,Tile.LUMEN))
        return w
    }
    val encounter=GlassbackEncounter()
    fun rest(w:Sandbox,light:LightKept):Boolean {
        val animals=Wildlife.nearby(w)
        check(encounter.canPauseAtCamp(w,x,campY,animals))
        check(!encounter.restAtCamp(w,x,campY,animals)) // safe action accepted, Resolve already full
        return light.recordAcceptedRest(w,x,campY)
    }
    fun away(w:Sandbox,light:LightKept) {
        var ticks=0
        while(w.x > -31.0 && ticks++<500) {
            w.tick(Input(move=-1)); light.observeTravel(w)
        }
        repeat(24){w.tick();light.observeTravel(w)}
        check(ticks<500)
        check(abs(floor(w.x).toInt()-x)+abs(floor(w.y).toInt()-lampY)>BeaconBearing.RADIUS)
        check(light.phase==LightKept.Phase.TAKE_BEARING)
    }
    fun approach(w:Sandbox,light:LightKept,onSample:(BeaconBearing.Observation)->Unit) {
        var ticks=0; var jump=false; var sample=false
        while(w.x < -18.55 && ticks++<500) {
            val prev=w.x
            w.tick(Input(move=1,jump=jump)); light.observeTravel(w)
            jump=!jump && abs(w.x-prev)<0.00001
            if(!sample) BeaconBearing.observe(w)?.let { observed ->
                check(BeaconBearing.sample(w)==observed.hint)
                check(observed.hint.range==BeaconBearing.Range.OUTER)
                sample=true; onSample(observed)
            }
        }
        check(sample && ticks<500)
        repeat(40){w.tick();light.observeTravel(w)}
    }
    val w=ready(); val state=LightKept()
    repeat(12){w.tick()}
    val first=w.encode()
    check(rest(w,state) && w.encode().contentEquals(first))
    check(!rest(w,state) && state.phase==LightKept.Phase.GO_BEYOND_BEACON)
    check(!state.observeBearing(w,BeaconBearing.observe(w)))
    away(w,state)
    check(!state.observeBearing(w,BeaconBearing.observe(w)))
    approach(w,state){seen->
        check(seen.sourceX==x && seen.sourceY==lampY)
        w.tick()
        check(!state.observeBearing(w,seen))
        val now=checkNotNull(BeaconBearing.observe(w))
        val before=w.encode(); val epoch=w.terrainEpoch
        val dismissed=SurveyNoticeLease()
        dismissed.revoke()
        if(dismissed.acknowledge()) state.observeBearing(w,now)
        check(state.phase==LightKept.Phase.TAKE_BEARING)
        val owned=SurveyNoticeLease()
        check(owned.isOpen() && owned.acknowledge() && !owned.acknowledge() && !owned.isOpen())
        check(state.observeBearing(w,now) && state.phase==LightKept.Phase.RETURN_TO_PERCH)
        check(!state.observeBearing(w,now) && w.encode().contentEquals(before) && w.terrainEpoch==epoch)
    }
    val returning=w.encode()
    check(!state.recordAcceptedRest(w,x+1,campY))
    check(rest(w,state) && state.phase==LightKept.Phase.COMPLETE && !rest(w,state))
    check(w.encode().contentEquals(returning) && LightKept().phase==LightKept.Phase.SEEK_PERCH)
    val different=ready(lumen=2); val unresolved=LightKept()
    check(different.place(x-3,lampY-2,Tile.LUMEN))
    repeat(12){different.tick()}
    check(rest(different,unresolved)); away(different,unresolved)
    approach(different,unresolved){seen->
        check(seen.sourceX==x-3 && seen.sourceY==lampY-2)
        check(!unresolved.observeBearing(different,seen))
    }
    check(!rest(different,unresolved) && unresolved.phase==LightKept.Phase.TAKE_BEARING)
    val altered=ready(); val moves=LightKept()
    repeat(12){altered.tick()}
    check(rest(altered,moves))
    val cost=altered.requiredMiningTicks(Tile.LUMEN)
    repeat(cost){i->
        check(altered.workMine(x,lampY)==if(i+1==cost) MineResult.MINED else MineResult.WORKING)
        altered.tick()
    }
    check(!moves.observeTravel(altered) && moves.phase==LightKept.Phase.SEEK_PERCH)
    check(!moves.recordAcceptedRest(altered,x,campY))
    println("Light Kept: seed4 out-of-range and explicit same-lamp outer bearing, safe second rest; stale, wrong-lamp and destroyed anchors refused")
}
