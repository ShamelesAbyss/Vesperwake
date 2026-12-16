package com.shamelessabyss.vesperwake.core
import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkPilotCut() {
    fun floor(s:Sandbox,x:Int)=(1..18).first { s.tile(x,it)==Tile.MOSS }
    val seed=(0L..1024L).first {
        val w=Sandbox(it)
        floor(w,0)==floor(w,1) && floor(w,1)==floor(w,2)
    }
    fun layout(second:Tile=Tile.STONE,roof:Boolean=false,pick:Boolean=true,moss:Int=2):Pair<Sandbox,Int> {
        val stock=Sandbox(seed); repeat(30){stock.tick()}
        val raw=stock.encode()
        ByteBuffer.wrap(raw).putInt(41,moss).putInt(49,6).putInt(53,1)
            .putInt(raw.size-4,CRC32().apply { update(raw,0,raw.size-4) }.value.toInt())
        val s=Sandbox.decode(raw); val y=floor(s,0)-1
        if(pick) check(s.craftMossboundPick())
        check(s.place(1,y,Tile.STONE) && s.place(2,y,second))
        if(roof) check(s.place(1,y-1,Tile.STONE))
        return s to y
    }
    fun rejects(s:Sandbox,y:Int,x:Int=1,d:Int=1) {
        val before=s.encode()
        check(!s.pilotCut(x,y,d) && before.contentEquals(s.encode()))
    }
    val (a,y)=layout()
    val epoch=a.terrainEpoch; val stone=a.count(Tile.STONE); val moss=a.count(Tile.MOSS)
    rejects(a,y,d=0); rejects(a,y,x=100)
    check(a.pilotCut(1,y,1) && a.terrainEpoch==epoch+1)
    check(a.count(Tile.STONE)==stone+2 && a.count(Tile.MOSS)==moss-1)
    check(a.tile(1,y)==Tile.AIR && a.tile(2,y)==Tile.AIR)
    check(a.tile(1,y+1)==Tile.MOSS && a.tile(2,y+1)==Tile.MOSS)
    val loaded=Sandbox.decode(a.encode())
    check(loaded.tile(1,y)==Tile.AIR && loaded.count(Tile.STONE)==stone+2)
    rejects(loaded,y)
    layout(second=Tile.LUMEN).let{(s,l)->rejects(s,l); check(s.tile(2,l)==Tile.LUMEN)}
    layout(roof=true).let{(s,l)->rejects(s,l)}
    layout(pick=false).let{(s,l)->rejects(s,l)}
    layout(moss=1).let{(s,l)->rejects(s,l)}
    layout().let{(s,l)->check(s.mine(2,l+1)); rejects(s,l)}
    println("Pilot Cut: lawful placement, negative patterns and byte-preserving rejection verified")
}
