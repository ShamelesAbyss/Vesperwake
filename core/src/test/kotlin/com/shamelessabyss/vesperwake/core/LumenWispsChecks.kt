package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkLumenWisps() {
    val a=Sandbox.begin(8L); repeat(30){a.tick()}
    val bytes=a.encode()
    ByteBuffer.wrap(bytes).putInt(49,1).putInt(53,3)
        .putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    val w=Sandbox.decode(bytes)
    val wallX=floor(w.x).toInt()+1; val wallY=floor(w.y).toInt()
    check(w.place(wallX,wallY,Tile.STONE)); repeat(6){w.tick(Input(move=1))}
    val ws=LumenWisps()
    check(!ws.launch(w,Double.NaN,1.0) && !ws.launch(w,0.0,0.0))
    check(!ws.launch(w,1.0,0.0) && w.count(Tile.LUMEN)==3 && ws.list().isEmpty())
    check(ws.launch(w,0.0,1.0) && ws.launch(w,0.0,1.0))
    check(!ws.launch(w,0.0,-1.0) && w.count(Tile.LUMEN)==1)
    repeat(7){w.tick();ws.step(w)}
    val settled=ws.list()
    check(settled.size==2 && settled.all{it.settled && w.tile(floor(it.x).toInt(),floor(it.y).toInt())==Tile.AIR})
    val emitter=ws.emitters().single()
    val window=CaveLightWindow()
    val baseline=window.sample(w,-8,2,20,20)
    val lit=window.sample(w,-8,2,20,20,ws.emitters())
    check(lit!==baseline && lit.at(emitter.x,emitter.y)==CaveLight.WISP)
    check(window.sample(w,-8,2,20,20,ws.emitters())===lit)
    check(lit.at(wallX,wallY)==0)
    val snapshot=w.encode(); check(Sandbox.decode(snapshot).count(Tile.LUMEN)==1)
    repeat(LumenWisps.LINGER_TICKS.toInt()){w.tick();ws.step(w)}
    check(ws.list().isEmpty() && ws.emitters().isEmpty() && w.count(Tile.LUMEN)==1)
    val air:(Int,Int)->Tile={_,_->Tile.AIR}
    check(LumenWisps.clearSegment(.85,.85,1.14,1.14,air))
    check(!LumenWisps.clearSegment(.85,.85,1.14,1.14){x,y -> if(x==1 && y==0)Tile.STONE else Tile.AIR})
    check(!LumenWisps.clearSegment(.85,.85,1.14,1.14){x,y -> if(x==0 && y==1)Tile.STONE else Tile.AIR})
    check(!LumenWisps.clearSegment(Double.POSITIVE_INFINITY,.5,0.0,.4,air))
    println("Lumen Wisps: bounded genuine collision, no-cost rejection, light occlusion, cache reuse and expiry")
}
