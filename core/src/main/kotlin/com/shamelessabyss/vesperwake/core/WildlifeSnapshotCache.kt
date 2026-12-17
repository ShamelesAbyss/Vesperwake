package com.shamelessabyss.vesperwake.core

/** Worker-lane memo of one exact Wildlife snapshot; does not choose a refresh cadence. */
class WildlifeSnapshotCache private constructor(private val sampler:(Sandbox)->List<Sighting>,private val authoritative:Boolean) {
    constructor():this(Wildlife::nearby,true)
    internal constructor(sampler:(Sandbox)->List<Sighting>):this(sampler,false)
    private var owner:Sandbox?=null
    private var tick=-1L
    private var epoch=-1L
    private var x=0.0
    private var y=0.0
    private var last:List<Sighting> = emptyList()

    /** Actual Wildlife has already checked first-solid MOSS and therefore air above each endpoint. */
    internal fun verifiedSurface(world:Sandbox,sightings:List<Sighting>):Boolean =
        authoritative && world===owner && tick==world.clockTicks && epoch==world.terrainEpoch &&
            x==world.x && y==world.y && sightings===last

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
