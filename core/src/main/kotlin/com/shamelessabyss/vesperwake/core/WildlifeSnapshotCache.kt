package com.shamelessabyss.vesperwake.core

/** Worker-lane memo of one exact Wildlife snapshot; does not choose a refresh cadence. */
class WildlifeSnapshotCache internal constructor(private val sampler:(Sandbox)->List<Sighting>) {
    constructor():this(Wildlife::nearby)
    private var owner:Sandbox?=null
    private var tick=-1L
    private var epoch=-1L
    private var x=0.0
    private var y=0.0
    private var last:List<Sighting> = emptyList()

    fun read(world:Sandbox):List<Sighting> {
        val now=world.clockTicks
        val terrain=world.terrainEpoch
        val px=world.x; val py=world.y
        if(owner===world && now==tick && terrain==epoch && px==x && py==y) return last
        val current=sampler(world)
        owner=world;tick=now;epoch=terrain;x=px;y=py;last=current
        return current
    }
}
