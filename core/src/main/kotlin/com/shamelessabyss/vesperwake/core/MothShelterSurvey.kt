package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** Optional session journal observation, made only by the existing explicit Survey. */
class MothShelterSurvey {
    class Sighting internal constructor(internal val light:BeaconBearing.Observation)
    var page:JournalPage?=null; private set

    private fun current(world:Sandbox,light:BeaconBearing.Observation)=light.owner===world &&
        light.tick==world.clockTicks && light.epoch==world.terrainEpoch &&
        light.observerX==floor(world.x).toInt() && light.observerY==floor(world.y).toInt()

    fun inspect(world:Sandbox,light:BeaconBearing.Observation?):Sighting? {
        if(page!=null || light==null || !current(world,light)) return null
        return if(MirrorMoths.nearby(world).any {
            it.behavior==MothBehavior.SHELTER && it.lanternX==light.sourceX && it.lanternY==light.sourceY
        }) Sighting(light) else null
    }

    /** Same simulation lane and same displayed Survey. No write to the world or save. */
    fun record(world:Sandbox,seen:Sighting?):Boolean {
        if(page!=null || seen==null || !current(world,seen.light)) return false
        page=JournalPage("Under the Eaves",
            "Survey found a mirror moth under cover beside your lamp in the rain. Its perch was close to the light.",
            "A field observation for this play session. The lamp’s bearing does not describe a walking route.")
        return true
    }
}
