package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkEnvironment() {
    fun legacy(world: Sandbox): ByteArray {
        val b = world.encode().copyOf(world.encode().size - 9)
        val buf = ByteBuffer.wrap(b)
        buf.putInt(4, 1)
        buf.putInt(b.size - 4, CRC32().also { it.update(b, 0, b.size - 4) }.value.toInt())
        return b
    }
    fun exercise(weather: Weather, roof: Boolean) {
        val seed=(0L..1024L).first { Sandbox(it).weatherAt(1)==weather }
        val world=Sandbox(seed)
        val top=(0..20).first { world.tile(1,it)==Tile.MOSS }
        check(world.mine(1,top))
        if(roof) check(world.place(1,top-1,Tile.MOSS))
        val restored=Sandbox.decode(legacy(world))
        check(restored.clockTicks==0L && restored.tile(1,top)==Tile.AIR)
        check(restored.count(Tile.MOSS)==world.count(Tile.MOSS))
        repeat(60) { world.tick(); restored.tick() }
        check(world.clockTicks==60L && world.dayPhase>0)
        val grows=weather==Weather.RAIN && !roof
        check(world.tile(1,top)==if(grows) Tile.MOSS else Tile.AIR)
        val setupChanges = if (roof) 2L else 1L
        val regrowthChanges = if (grows) 1L else 0L
        check(world.terrainEpoch == setupChanges + regrowthChanges)
        check(restored.terrainEpoch == regrowthChanges)
        check(world.encode().contentEquals(restored.encode()))
        val saved=Sandbox.decode(world.encode())
        check(saved.clockTicks==60L && saved.weatherAt(1)==weather)
        repeat(1810) { world.tick(); saved.tick() }
        check(world.encode().contentEquals(saved.encode()))
    }
    exercise(Weather.CLEAR,false)
    exercise(Weather.RAIN,false)
    exercise(Weather.RAIN,true)
    val world=Sandbox(3)
    repeat(Sandbox.DAY_TICKS.toInt()) { world.tick() }
    check(world.clockTicks==Sandbox.DAY_TICKS && world.dayPhase==0.0)
    println("Weather replay, exposed moss regrowth, roof protection and v1 migration passed")
}

