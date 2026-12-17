package com.shamelessabyss.vesperwake.core

enum class RainShelterStatus(val text:String) {
    NOT_READY("Shelter reading not ready."),
    DRY_REGION("No rain is falling in this region right now."),
    WET_EXPOSED("Rain is falling here, and this spot is exposed."),
    WET_COVERED("Rain is falling in this region, but overhead terrain shelters this spot.")
}

/** Worker-lane reuse of a completed weather/shelter observation, without new terrain reads. */
class RainShelterSurvey {
    private var owner:Sandbox?=null
    private var tick=-1L
    private var epoch=-1L
    private var x=0
    private var y=0
    private var status=RainShelterStatus.NOT_READY

    /** Call immediately after the actual weather and shelter read for this cell. */
    fun record(world:Sandbox,column:Int,row:Int,weather:Weather,sheltered:Boolean) {
        owner=world
        tick=world.clockTicks
        epoch=world.terrainEpoch
        x=column
        y=row
        status=if(weather!=Weather.RAIN) RainShelterStatus.DRY_REGION
            else if(sheltered) RainShelterStatus.WET_COVERED else RainShelterStatus.WET_EXPOSED
    }

    fun statusAt(world:Sandbox,column:Int,row:Int):RainShelterStatus =
        if(world===owner && world.clockTicks==tick && world.terrainEpoch==epoch && x==column && y==row) status
        else RainShelterStatus.NOT_READY
}
