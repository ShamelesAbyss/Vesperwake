package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkFenWeatherSeam() {
    val boundary=Sandbox.WEATHER_TICKS
    val bytes=Sandbox(15).encode()
    val buffer=ByteBuffer.wrap(bytes)
    buffer.putDouble(24,2.0) // v3 fixture: controlled airborne position above the natural datum
    buffer.putLong(bytes.size-13,boundary-2)
    buffer.putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    val world=Sandbox.decode(bytes)
    check(RegionClimate.at(-1)==Biome.LANTERNFEN && RegionClimate.at(0)==Biome.LANTERNFEN)
    check(world.groundDatum(-1)==4 && world.groundDatum(0)==4)
    check(world.mine(-1,4) && world.mine(0,4) && world.count(Tile.MOSS)==2)
    val clone=Sandbox.decode(world.encode())
    world.tick(); clone.tick()
    check(world.clockTicks==boundary-1)
    check(world.tile(-1,4)==Tile.AIR && world.tile(0,4)==Tile.AIR)
    check(world.weatherAt(-1)==Weather.RAIN && world.weatherAt(0)==Weather.CLEAR)
    world.tick(); clone.tick()
    check(world.clockTicks==boundary)
    check(world.weatherAt(-1)==Weather.CLEAR && world.weatherAt(0)==Weather.RAIN)
    check(world.tile(-1,4)==Tile.AIR && world.tile(0,4)==Tile.MOSS)
    check(world.count(Tile.MOSS)==2 && clone.count(Tile.MOSS)==2)
    check(world.terrainEpoch==3L && clone.terrainEpoch==1L)
    check(world.encode().contentEquals(clone.encode()))
    println("Fen seam: signed weather boundary, growth cadence and save replay passed")
}
