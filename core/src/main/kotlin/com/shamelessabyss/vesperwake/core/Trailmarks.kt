package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor

data class Trailmark(val id: Int, val x: Int, val y: Int)
data class TrailmarkBearing(val markId:Int,val columns:Int,val depth:Int)
data class TrailRoute(val mark: Trailmark, val steps: Int, val direction: Int)

/** Local, session-only markers. Hints never promise climbs, jumps, or falls. */
class Trailmarks {
    companion object {
        const val CAPACITY = 8
        const val RADIUS = 16
        private fun stand(tile: (Int, Int) -> Tile, x: Int, y: Int) =
            tile(x, y) == Tile.AIR && tile(x, y - 1) == Tile.AIR && tile(x, y + 1) != Tile.AIR
    }
    private val pins = ArrayList<Trailmark>(CAPACITY)
    private var nextId = 1
    private var revision = 0L
    var focusedId:Int?=null
        private set
    private var bearingOwner:Sandbox?=null
    private var lastBearingX=0
    private var lastBearingY=0
    private var lastBearingEpoch=-1L
    private var lastBearingRevision=-1L
    private var lastBearing:TrailmarkBearing?=null
    private var routeWorld: Sandbox? = null
    private var routeX = 0
    private var routeY = 0
    private var routeTerrain = -1L
    private var routeRevision = -1L
    private var lastRoute: TrailRoute? = null

    fun list(): List<Trailmark> = pins.toList()
    fun place(world: Sandbox): Trailmark? {
        if(bearingOwner!=null && bearingOwner!==world) return null
        return placeAt(world::tile,floor(world.x).toInt(),floor(world.y).toInt())?.also{bearingOwner=world}
    }
    internal fun placeAt(tile: (Int, Int) -> Tile, x: Int, y: Int): Trailmark? {
        if (x !in -999999..999999 || y !in -94..126 || !stand(tile, x, y)) return null
        pins.firstOrNull { it.x == x && it.y == y }?.let { return it }
        if (pins.size >= CAPACITY || nextId == Int.MAX_VALUE) return null
        return Trailmark(nextId++, x, y).also { pins.add(it); revision++ }
    }
    /** Select a session destination. An invalid request leaves the previous choice intact. */
    fun focus(id:Int?):Boolean {
        if(id!=null && pins.none { it.id==id }) return false
        if(focusedId!=id) { focusedId=id; revision++ }
        return true
    }

    fun remove(id: Int): Boolean {
        val index = pins.indexOfFirst { it.id == id }
        if (index < 0) return false
        pins.removeAt(index)
        if(focusedId==id) focusedId=null
        revision++
        return true
    }
    /** Displacement to one deliberately selected, still usable pin; not a route or visibility check. */
    fun focusedBearing(world:Sandbox):TrailmarkBearing? {
        val id=focusedId ?: return null
        if(world!==bearingOwner) return null
        val x=floor(world.x).toInt(); val y=floor(world.y).toInt()
        if(x==lastBearingX && y==lastBearingY && world.terrainEpoch==lastBearingEpoch &&
            revision==lastBearingRevision) return lastBearing
        lastBearingX=x; lastBearingY=y; lastBearingEpoch=world.terrainEpoch; lastBearingRevision=revision
        lastBearing=pins.firstOrNull{it.id==id && stand(world::tile,it.x,it.y)}?.let{
            TrailmarkBearing(it.id,it.x-x,it.y-y)
        }
        return lastBearing
    }

    /** A route endpoint's exact grounded arrival, never inferred from zero walking tiles. */
    fun arrival(world:Sandbox):Trailmark? {
        if(bearingOwner!==world) return null
        val route=route(world)?.takeIf { it.steps==0 } ?:return null
        val support=world.groundedCell()
        if(support==Long.MIN_VALUE) return null
        return route.mark.takeIf {
            (support shr 32).toInt()==it.x && support.toInt()==it.y+1
        }
    }

    fun route(world: Sandbox): TrailRoute? {
        val x = floor(world.x).toInt()
        val y = floor(world.y).toInt()
        if (world === routeWorld && x == routeX && y == routeY &&
            routeTerrain == world.terrainEpoch && routeRevision == revision) return lastRoute
        routeWorld = world; routeX = x; routeY = y; routeTerrain = world.terrainEpoch; routeRevision = revision
        lastRoute = routeAt(world::tile, x, y)
        return lastRoute
    }
    internal fun routeAt(tile: (Int, Int) -> Tile, x: Int, y: Int): TrailRoute? {
        if (pins.isEmpty() || x !in -999999..999999 || y !in -94..126 || !stand(tile, x, y)) return null
        var west = x
        var east = x
        val minX = maxOf(x - RADIUS, -999999)
        val maxX = minOf(x + RADIUS, 999999)
        while (west > minX && stand(tile, west - 1, y)) west--
        while (east < maxX && stand(tile, east + 1, y)) east++
        var nearest: Trailmark? = null
        var distance = RADIUS + 1
        for (pin in pins) {
            if ((focusedId!=null && pin.id!=focusedId) || pin.y != y || pin.x !in west..east) continue
            val steps = abs(pin.x - x)
            if (steps < distance) { nearest = pin; distance = steps }
        }
        return nearest?.let { TrailRoute(it, distance, it.x.compareTo(x)) }
    }
}
