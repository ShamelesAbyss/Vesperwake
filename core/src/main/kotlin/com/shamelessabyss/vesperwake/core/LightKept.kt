package com.shamelessabyss.vesperwake.core

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.floor

/** UI dismissal and worker acknowledgement compete for exactly one Survey message. */
class SurveyNoticeLease {
    private val open=AtomicBoolean(true)
    fun isOpen():Boolean=open.get()
    fun acknowledge():Boolean=open.compareAndSet(true,false)
    fun revoke() { open.set(false) }
}

/** One journal observation sequence on one Field worker; not serialized, no rewards. */
class LightKept {
    enum class Phase { SEEK_PERCH, GO_BEYOND_BEACON, TAKE_BEARING, RETURN_TO_PERCH, COMPLETE }
    var phase=Phase.SEEK_PERCH; private set
    private data class Anchor(val x:Int,val y:Int) { val lampY get()=y-1 }
    private var anchor:Anchor?=null
    private var owner:Sandbox?=null
    private var departed=-1L
    private var validatedEpoch=-1L

    private fun reset() { anchor=null; departed=-1L; validatedEpoch=-1L; phase=Phase.SEEK_PERCH }
    private fun live(world:Sandbox):Anchor? {
        if(owner!==world) { owner=world; reset() }
        val a=anchor ?: return null
        if(phase!=Phase.COMPLETE && validatedEpoch!=world.terrainEpoch) {
            if(world.landmarkAt(a.x,a.y)?.kind!=LandmarkKind.LANTERN_PERCH) {
                reset()
                return null
            }
            validatedEpoch=world.terrainEpoch
        }
        return a
    }

    /** On the authoritative lane after movement and edits; true only on advancement. */
    fun observeTravel(world:Sandbox):Boolean {
        val a=live(world) ?: return false
        if(phase!=Phase.GO_BEYOND_BEACON) return false
        val distance=abs(floor(world.x).toInt()-a.x)+abs(floor(world.y).toInt()-a.lampY)
        if(distance<=BeaconBearing.RADIUS) return false
        departed=world.clockTicks
        phase=Phase.TAKE_BEARING
        return true
    }

    /** Called on the same lane only for an explicit Survey sampling action. */
    fun observeBearing(world:Sandbox,seen:BeaconBearing.Observation?):Boolean {
        val a=live(world) ?: return false
        if(phase!=Phase.TAKE_BEARING || seen==null || seen.owner!==world ||
            seen.tick!=world.clockTicks || seen.tick<=departed || seen.epoch!=world.terrainEpoch ||
            seen.observerX!=floor(world.x).toInt() || seen.observerY!=floor(world.y).toInt() ||
            seen.sourceX!=a.x || seen.sourceY!=a.lampY || seen.hint.range==BeaconBearing.Range.NEAR) return false
        phase=Phase.RETURN_TO_PERCH
        return true
    }

    /** Call after the existing deliberate, safe Rest command was accepted, not on mere proximity. */
    fun recordAcceptedRest(world:Sandbox,campX:Int,campY:Int):Boolean {
        val alreadyTracked=world===owner && anchor!=null
        val a=live(world)
        if(phase==Phase.COMPLETE || (alreadyTracked && a==null) ||
            !world.canRestAtCamp(campX,campY) || world.landmarkAt(campX,campY)?.kind!=LandmarkKind.LANTERN_PERCH)
            return false
        if(a==null) {
            anchor=Anchor(campX,campY)
            validatedEpoch=world.terrainEpoch
            phase=Phase.GO_BEYOND_BEACON
            return true
        }
        if(phase!=Phase.RETURN_TO_PERCH || a.x!=campX || a.y!=campY) return false
        phase=Phase.COMPLETE
        return true
    }

    fun journalPage():JournalPage=when(phase) {
        Phase.SEEK_PERCH->JournalPage(TITLE,"No return recorded.","Rest at an installed, lit Lantern Perch.")
        Phase.GO_BEYOND_BEACON->JournalPage(TITLE,"You rested at the perch.","Travel beyond that lamp’s bearing range.")
        Phase.TAKE_BEARING->JournalPage(TITLE,"You traveled beyond its bearing.","Head back toward your perch. Open Survey when its lamp is ${BeaconBearing.Range.MID.minimum}–${BeaconBearing.RADIUS} map tiles away.")
        Phase.RETURN_TO_PERCH->JournalPage(TITLE,"You took the same lamp’s bearing.","Return and rest at that perch again. A bearing is not a route.")
        Phase.COMPLETE->JournalPage(TITLE,"You found your way back to the light you kept.","Recorded for this play session only.")
    }
    companion object { const val TITLE="Light Kept" }
}
