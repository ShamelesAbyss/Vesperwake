package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkCavePixelGeometry() {
    val bytes=Sandbox.begin(0).encode()
    val b=ByteBuffer.wrap(bytes).putDouble(16,13.5).putDouble(24,28.28)
    b.putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    val world=Sandbox.decode(bytes)
    check(b.getInt(57)==0 && Tile.entries.all{world.count(it)==0})
    val strata=StrataWindow()
    val z=checkNotNull(strata.sample(world,5,18))
    check(strata.sample(world,5,18)===z)
    check(z.elevation(15-z.first)==9 && z.elevation(16-z.first)==10 && z.elevation(17-z.first)==9)
    check(CaveStrata.depth(1)==7 && CaveStrata.depth(2)==16 && CaveStrata.depth(3)==32)
    check(RegionClimate.at(15)==Biome.LANTERNFEN && RegionClimate.at(16)==Biome.LANTERNFEN)
    val window=CaveLightWindow(placedOnly=true)
    val light=window.sample(world,5,21,18,15)
    for((x,y) in listOf(16 to 25,16 to 26,15 to 28,7 to 26)) check(world.tile(x,y)==Tile.AIR)
    check(light.at(16,25)==0 && light.at(16,26)==0 && light.at(15,28)==2)
    check(light.at(7,26)==0 && CaveLight.sample(world,5,21,18,15).at(7,26)==6)
    check(world.tile(15,23)==Tile.LUMEN && !world.isPlacedLumen(15,23) && light.at(15,23)==0)
    check(OreVisibility.appearance(world,light,15,23)==OreVisibility.HIDDEN)
    check(world.tile(7,24)==Tile.LUMEN && light.at(7,24)==0)
    check(OreVisibility.appearance(world,light,7,24)==OreVisibility.HIDDEN)
    // Controlled solver source, not a cast route. Existing landscape and inventory are untouched.
    val lightWithWisp=window.sample(world,5,21,18,15,listOf(WispEmitter(7,26)))
    check(lightWithWisp.at(7,26)==6 && lightWithWisp.at(7,24)==0)
    check(OreVisibility.appearance(world,lightWithWisp,7,24)==OreVisibility.NATURAL)
    check(OreVisibility.appearance(world,lightWithWisp,15,23)==OreVisibility.HIDDEN)
    check(window.sample(world,5,21,18,15).at(7,26)==0)
    check(bytes.contentEquals(world.encode()))
    repeat(60){world.tick()}
    check(world.x==13.5 && world.y==28.28)
    println("Seed 0 cave proof geometry: bare 1/2, player-lit band 2, offlight natural ore, bounded Wisp and stable pose passed")
}
