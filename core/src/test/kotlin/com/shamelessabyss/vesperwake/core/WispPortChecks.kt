package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkWispPort() {
    val bytes=Sandbox.begin(8).encode()
    val b=ByteBuffer.wrap(bytes).putInt(53,2)
    b.putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    val world=Sandbox.decode(bytes)
    val w=LumenWisps()
    check(w.launch(world,0.0,-1.0))
    repeat((LumenWisps.FLIGHT_TICKS+LumenWisps.LINGER_TICKS).toInt()){world.tick()}
    w.step(world)
    check(w.list().isEmpty() && w.emitters().isEmpty() && world.count(Tile.LUMEN)==1)
    check(w.launch(world,0.0,-1.0))
    val saved=world.encode(); val restored=Sandbox.decode(saved)
    w.step(restored)
    check(w.list().isEmpty() && w.emitters().isEmpty() && restored.count(Tile.LUMEN)==0)
    check(restored.encode().contentEquals(saved))
    val x=floor(world.x).toInt(); val top=(0..20).first{world.tile(x,it)==Tile.MOSS}
    val field=CaveLightWindow(placedOnly=true)
    val none=field.sample(world,-4,top-3,9,14)
    val natural=WispEmitter(x,top+5)
    check(world.tile(natural.x,natural.y)==Tile.LUMEN && none.at(natural.x,natural.y)==0)
    val sky=WispEmitter(x+3,top-2)
    val lit=field.sample(world,-4,top-3,9,14,listOf(sky,natural))
    check(lit.at(sky.x,sky.y)==CaveLight.WISP && lit.at(natural.x,natural.y)==0)
    check(field.sample(world,-4,top-3,9,14,listOf(sky,natural))===lit)
    val off=field.sample(world,-4,top-3,9,14)
    for(i in -4..4) for(j in top-3..top+10) check(off.at(i,j)==none.at(i,j))
    println("Wisp port: bounded missed-tick expiry, save/reload no refund, placedOnly opacity and cache invalidation passed")
}
