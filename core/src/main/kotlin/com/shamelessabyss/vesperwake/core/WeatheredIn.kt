package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** A single session observation; does not perform a rest, confer protection, or persist anywhere. */
class WeatheredIn {
    var page:JournalPage?=null
        private set

    /** World lane only, immediately after the camp action has accepted this rest. */
    fun recordAcceptedRest(world:Sandbox,campX:Int,campY:Int,survey:RainShelterSurvey):Boolean {
        if(page!=null || !world.isCamp(campX,campY)) return false
        val x=floor(world.x).toInt()
        val y=floor(world.y).toInt()
        if(survey.statusAt(world,x,y)!=RainShelterStatus.WET_COVERED) return false
        page=JournalPage("Weathered In", "You rested at a Trail Camp while overhead terrain sheltered your spot from rain.",
            "Recorded for this play session. A roof does not guarantee safety from creatures.")
        return true
    }
}
