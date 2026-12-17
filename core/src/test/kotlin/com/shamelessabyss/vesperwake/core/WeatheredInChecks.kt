package com.shamelessabyss.vesperwake.core

import kotlin.math.floor
import kotlin.math.hypot

/** Actual campaign starter route earned the camp and all supplies before forking the exact bytes. */
fun checkWeatheredInEarned(w:Sandbox,camp:ToolRay.Cell) {
    var steps=0
    while(w.x>6.8 && steps++<40) w.tick(Input(move=-1))
    repeat(12){w.tick()}
    check(w.isCamp(camp.x,camp.y))
    val x=floor(w.x).toInt()
    val y=floor(w.y).toInt()
    val local=RainShelterSurvey()
    val probe=RainShelterProbe()
    val note=WeatheredIn()
    val encounter=GlassbackEncounter()
    fun scan():RainShelterStatus {
        val weather=w.weatherAt(x)
        local.record(w,x,y,weather,weather==Weather.RAIN && probe.sheltered(w,x,y))
        return local.statusAt(w,x,y)
    }
    fun await(weather:Weather) {
        var elapsed=0
        while((w.weatherAt(x)!=weather || !encounter.canPauseAtCamp(w,camp.x,camp.y,Wildlife.nearby(w))) &&
            elapsed++<8*Sandbox.WEATHER_TICKS) w.tick()
        check(elapsed<8*Sandbox.WEATHER_TICKS && w.weatherAt(x)==weather)
        check(floor(w.x).toInt()==x && floor(w.y).toInt()==y)
    }
    fun rest(expect:Boolean) {
        val animals=Wildlife.nearby(w)
        val saved=w.encode()
        check(encounter.canPauseAtCamp(w,camp.x,camp.y,animals))
        check(!encounter.restAtCamp(w,camp.x,camp.y,animals)) // Full Resolve; accepted quiet rest, not recovery.
        check(note.recordAcceptedRest(w,camp.x,camp.y,local)==expect && w.encode().contentEquals(saved))
    }

    check(w.tile(x,y)==Tile.AIR && w.openSkyAboveColumn(x,y))
    await(Weather.CLEAR)
    check(scan()==RainShelterStatus.DRY_REGION)
    rest(false)
    await(Weather.RAIN)
    check(scan()==RainShelterStatus.WET_EXPOSED)
    rest(false)

    val roofY=y-3
    val dx=x+.5-w.x; val dy=roofY+.5-w.y
    val strength=(hypot(dx,dy)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
    check(strength in 0.0..1.0 && ToolRay.trace(w.x,w.y,dx,dy,strength,w::tile).build==ToolRay.Cell(x,roofY))
    val source=(x+1..x+3).flatMap { mx -> (y..y+4).map { my -> ToolRay.Cell(mx,my) } }.first { cell ->
        w.tile(cell.x,cell.y)==Tile.MOSS &&
            ToolRay.trace(w.x,w.y,cell.x+.5-w.x,cell.y+.5-w.y,1.0,w::tile).mine==cell
    }
    val material=Tile.MOSS
    check(w.workMine(source.x,source.y)==MineResult.MINED)
    check(scan()==RainShelterStatus.WET_EXPOSED) // Read again after the earned material changes terrain.
    val before=w.count(material)
    check(w.place(x,roofY,material) && w.count(material)==before-1)
    check(local.statusAt(w,x,y)==RainShelterStatus.NOT_READY && !note.recordAcceptedRest(w,camp.x,camp.y,local))
    check(scan()==RainShelterStatus.WET_COVERED)
    check(!note.recordAcceptedRest(w,camp.x+1,camp.y,local))
    check(!note.recordAcceptedRest(Sandbox.decode(w.encode()),camp.x,camp.y,local))
    rest(true)
    rest(false)
    check(note.page?.title=="Weathered In" && WeatheredIn().page==null)
    println("WEATHERED_IN_PASS: actual seed6 camp/rest, earned placed roof at ($x,$roofY), dry/exposed/stale denied, one byte-neutral note")
}
