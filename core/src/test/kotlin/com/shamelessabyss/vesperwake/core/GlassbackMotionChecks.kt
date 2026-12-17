package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkGlassbackMotion() {
    for(substrate in listOf(Tile.MOSS,Tile.EARTH,Tile.STONE)) {
        val (world,from)=motionPlatform(substrate)
        val to=from.copy(x=from.x+1)
        val motion=MosskipperMotion()
        check(motion.observe(world,listOf(from),false).gait(from,world.clockTicks)==0.0)
        world.tick()
        val moving=motion.observe(world,listOf(to),false)
        check(moving.visualX(to,world.clockTicks)==from.x.toDouble())
        check(kotlin.math.abs(moving.gait(to,world.clockTicks+1))>.1)
        check(moving.visualX(to,world.clockTicks+7)==to.x.toDouble())
        check(moving.gait(to,world.clockTicks+7)==0.0)
    }

    // The expanded footing belongs only to Glassbacks; Mosskippers remain moss-only.
    run {
        val (world,from)=motionPlatform(Tile.EARTH)
        val mosskipper=from.copy(species=Species.MOSSKIPPER)
        val moved=mosskipper.copy(x=mosskipper.x+1)
        val motion=MosskipperMotion()
        motion.observe(world,listOf(mosskipper),false)
        world.tick()
        val frame=motion.observe(world,listOf(moved),false)
        check(frame.visualX(moved,world.clockTicks)==moved.x.toDouble())
        check(frame.gait(moved,world.clockTicks+1)==0.0)
    }

    // A changed ground coordinate or unsupported footing cannot create a Glassback tween.
    for(substrate in listOf(Tile.LUMEN)) {
        val (world,from)=motionPlatform(substrate)
        val to=from.copy(x=from.x+1)
        val motion=MosskipperMotion()
        motion.observe(world,listOf(from),false)
        world.tick()
        val frame=motion.observe(world,listOf(to),false)
        check(frame.visualX(to,world.clockTicks)==to.x.toDouble())
        check(frame.gait(to,world.clockTicks+1)==0.0)
    }
    run {
        val (world,from)=motionPlatform(Tile.STONE)
        val moved=from.copy(x=from.x+1,ground=from.ground+1)
        val motion=MosskipperMotion()
        motion.observe(world,listOf(from),false)
        world.tick()
        val frame=motion.observe(world,listOf(moved),false)
        check(frame.visualX(moved,world.clockTicks)==moved.x.toDouble())
        check(frame.gait(moved,world.clockTicks+1)==0.0)
    }

    // Unknown sampling gaps, reduced motion, and terrain epoch changes all snap instead of sliding.
    run {
        val (world,from)=motionPlatform(Tile.EARTH)
        val to=from.copy(x=from.x+1)
        val motion=MosskipperMotion()
        motion.observe(world,listOf(from),false)
        repeat(2) { world.tick() }
        val gap=motion.observe(world,listOf(to),false)
        check(gap.visualX(to,world.clockTicks)==to.x.toDouble())
        check(gap.gait(to,world.clockTicks+1)==0.0)
    }
    run {
        val (world,from)=motionPlatform(Tile.STONE)
        val to=from.copy(x=from.x+1)
        val motion=MosskipperMotion()
        motion.observe(world,listOf(from),false)
        world.tick()
        val reduced=motion.observe(world,listOf(to),true)
        check(reduced.visualX(to,world.clockTicks)==to.x.toDouble())
        check(reduced.gait(to,world.clockTicks+1)==0.0)
    }
    run {
        val (world,from)=motionPlatform(Tile.EARTH)
        val to=from.copy(x=from.x+1)
        val motion=MosskipperMotion()
        motion.observe(world,listOf(from),false)
        val surface=checkNotNull(world.firstWildlifeGround(from.x)).y
        check(world.mine(from.x+1,surface))
        world.tick()
        val invalidated=motion.observe(world,listOf(to),false)
        check(invalidated.visualX(to,world.clockTicks)==to.x.toDouble())
        check(invalidated.gait(to,world.clockTicks+1)==0.0)
    }

    // Production cache replays are not observations: a stale Glassback sample is rejected and cleared.
    run {
        var fixture:Triple<Sandbox,WildlifeSnapshotCache,List<Sighting>>?=null
        for(seed in -128L..128L) {
            val candidate=Sandbox.begin(seed)
            repeat(8_000) { candidate.tick() }
            val candidateCache=WildlifeSnapshotCache()
            val sample=candidateCache.read(candidate)
            if(sample.any { it.species==Species.GLASSBACK }) {
                fixture=Triple(candidate,candidateCache,sample)
                break
            }
        }
        val (world,cache,cached)=checkNotNull(fixture)
        val motion=MosskipperMotion(normalSamplePeriod=12)
        motion.observeCached(world,cached,cache,false)
        repeat(12) { world.tick() }
        val stale=motion.observeCached(world,cached,cache,false)
        for(animal in cached) if(animal.species==Species.GLASSBACK) {
            check(stale.visualX(animal,world.clockTicks)==animal.x.toDouble())
            check(stale.gait(animal,world.clockTicks+1)==0.0)
        }
    }
    println("GLASSBACK_MOTION_PASS: confirmed adjacent moves on moss/earth/stone; unsupported, changed-ground, stale, gap, epoch, reduced-motion and idle snaps")
}

/** Build a real Sandbox snapshot containing a two-cell elevated test footing. */
private fun motionPlatform(substrate:Tile):Pair<Sandbox,Sighting> {
    val original=Sandbox.begin(-117)
    repeat(40) { original.tick() }
    val x=floor(original.x).toInt()
    val surface=checkNotNull(original.firstWildlifeGround(x)).y
    val platformY=surface-3
    val encoded=original.encode()
    check(encoded.size==74)
    val bytes=ByteArray(92)
    encoded.copyOfRange(0,57).copyInto(bytes)
    val buffer=ByteBuffer.wrap(bytes)
    buffer.putInt(57,2)
    buffer.putInt(61,x); buffer.putInt(65,platformY); bytes[69]=substrate.ordinal.toByte()
    buffer.putInt(70,x+1); buffer.putInt(74,platformY); bytes[78]=substrate.ordinal.toByte()
    encoded.copyOfRange(61,70).copyInto(bytes,79)
    buffer.putInt(88,CRC32().apply { update(bytes,0,88) }.value.toInt())
    val world=Sandbox.decode(bytes)
    return world to Sighting(91L,Species.GLASSBACK,x,platformY,Intent.WARN)
}
