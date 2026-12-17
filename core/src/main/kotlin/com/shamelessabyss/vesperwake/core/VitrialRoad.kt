package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** One field-session journal witness for the admitted clear-night biome cues; not an audio receipt. */
class VitrialRoad {
    internal enum class Phase { SEEK_FEN, SEEK_STEPPE, RETURN_TO_FEN, COMPLETE }
    internal var phase=Phase.SEEK_FEN; private set
    private var owner:Sandbox?=null
    private var lastTick=-1L
    var page:JournalPage?=null; private set

    /** Single worker lane after the fixed tick. Proposed and admitted must be from that same tick. */
    fun observe(world:Sandbox,proposed:Moonwake,admitted:Moonwake):Boolean {
        if(owner!==world) {
            owner=world;lastTick=-1L;phase=Phase.SEEK_FEN;page=null
        }
        if(phase==Phase.COMPLETE) return false
        val tick=world.clockTicks
        if(tick<=lastTick) return false
        if(lastTick>=0L && tick-lastTick!=1L) phase=Phase.SEEK_FEN
        lastTick=tick
        if(proposed!=Moonwake.CLEAR_NIGHT && proposed!=Moonwake.VITRIAL_HUSH) {
            phase=Phase.SEEK_FEN
            return false
        }
        if(proposed!=admitted) return false
        val wanted=if(phase==Phase.SEEK_STEPPE) Moonwake.VITRIAL_HUSH else Moonwake.CLEAR_NIGHT
        if(admitted!=wanted) return false
        val steppe=RegionClimate.at(floor(world.x).toInt())==Biome.VITRIAL_STEPPE
        if(steppe!=(wanted==Moonwake.VITRIAL_HUSH)) return false
        when(phase) {
            Phase.SEEK_FEN -> phase=Phase.SEEK_STEPPE
            Phase.SEEK_STEPPE -> phase=Phase.RETURN_TO_FEN
            Phase.RETURN_TO_FEN -> {
                phase=Phase.COMPLETE
                page=PASSAGE
                return true
            }
            Phase.COMPLETE -> Unit
        }
        return false
    }

    companion object {
        private val PASSAGE=JournalPage("Vitrial Road",
            "You crossed into the Vitrial Steppe on a clear night and returned to Lanternfen.",
            "Recorded for this play session.")
    }
}

