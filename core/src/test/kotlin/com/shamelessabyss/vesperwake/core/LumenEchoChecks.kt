package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkLumenEcho() {
    check(LumenEcho.locate(0,0){_,_->Tile.AIR}==null)
    check(LumenEcho.locate(0,0){x,y->if(y==0 && (x==-3 || x==3)) Tile.LUMEN else Tile.AIR}==EchoDiscovery(-3,0,3))
    check(LumenEcho.locate(0,0){x,y->if(x==1) Tile.STONE else if(x==2 && y==0) Tile.LUMEN else Tile.AIR}==null)
    check(LumenEcho.locate(0,0){x,y->if(x==1 && y!=2) Tile.STONE else if(x==2 && y==0) Tile.LUMEN else Tile.AIR}==EchoDiscovery(2,0,6))
    check(LumenEcho.locate(0,0){x,y->if(x==8 && y==0) Tile.LUMEN else Tile.AIR}==null)
    check(LumenEcho.locate(0,0){x,y->if(x==7 && y==0) Tile.LUMEN else Tile.AIR}==EchoDiscovery(7,0,7))
    val empty=Sandbox(7); val before=empty.encode()
    check(LumenEcho().pulse(empty)==null && before.contentEquals(empty.encode()))
    // Valid occupied inventory and grounded relocation fixture. No terrain changes or injected ore.
    var fixture:Sandbox?=null
    search@ for(seed in 0L..24L) {
        val natural=Sandbox(seed)
        for(y in 11..42) for(x in -14..14) {
            if(natural.tile(x,y+1)==Tile.AIR || natural.tile(x,y)!=Tile.AIR || natural.tile(x,y-1)!=Tile.AIR) continue
            if(LumenEcho.locate(x,y,natural::tile)==null) continue
            val bytes=natural.encode()
            val buffer=ByteBuffer.wrap(bytes).putDouble(16,x+.5).putDouble(24,y+.27).putInt(53,2)
            val crc=CRC32().apply { update(bytes,0,bytes.size-4) }
            buffer.putInt(bytes.size-4,crc.value.toInt())
            fixture=Sandbox.decode(bytes)
            break@search
        }
    }
    val w=checkNotNull(fixture)
    check(w.count(Tile.LUMEN)==2)
    val echo=LumenEcho()
    val hit=checkNotNull(echo.pulse(w))
    check(w.tile(hit.x,hit.y)==Tile.LUMEN && !w.isPlacedLumen(hit.x,hit.y) && w.count(Tile.LUMEN)==1)
    val fired=w.encode()
    check(echo.pulse(w)==null && fired.contentEquals(w.encode()))
    check(Sandbox.decode(fired).count(Tile.LUMEN)==1)
    repeat(LumenEcho.COOLDOWN.toInt()){w.tick()}
    check(echo.pulse(w)!=null && w.count(Tile.LUMEN)==0)
    println("Lumen Echo: solid barriers, nearby natural ore, real inventory cost, cooldown and persistence passed")
}
