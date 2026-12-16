package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkMirrorMoths() {
    val lamps=setOf(0 to 0,3 to 0,-3 to 0,6 to 0)
    val placed:(Int,Int)->Boolean={x,y -> (x to y) in lamps}
    val open:(Int,Int)->Tile={x,y -> if(placed(x,y)) Tile.LUMEN else Tile.AIR}
    fun s(phase:Double=.5,t:Long=12,weather:Weather=Weather.CLEAR,tile:(Int,Int)->Tile=open,built:(Int,Int)->Boolean=placed)=
        MirrorMoths.sample(17L,t,phase,0,0,{weather},built,tile)
    val dusk=s(); check(dusk.size==3 && dusk.all{it.behavior==MothBehavior.ORBIT})
    check(dusk==s() && dusk!=s(t=24))
    check(s(phase=.2).isEmpty() && s(built={_,_->false}).isEmpty())
    for(t in 0L..240L) for(m in s(t=t)) check(open(floor(m.x).toInt(),floor(m.y).toInt())==Tile.AIR)
    val rain=s(weather=Weather.RAIN)
    check(rain.isNotEmpty() && rain.all{it.behavior==MothBehavior.SHELTER})
    val sealed:(Int,Int)->Tile={x,y -> if(placed(x,y)) Tile.LUMEN else Tile.STONE}
    check(s(tile=sealed).isEmpty() && s(tile=sealed,weather=Weather.RAIN).isEmpty())
    val broken:(Int,Int)->Tile={x,y ->
        when { x==0 && y==0 -> Tile.LUMEN; y == -1 -> Tile.AIR; else -> Tile.STONE }
    }
    for(t in 0L..90) {
        val m=s(t=t,tile=broken,built={x,y->x==0&&y==0}).single()
        check(floor(m.y).toInt()==-1 && m.x in -.5..1.5)
    }
    val w=Sandbox.begin(7L); val raw=w.encode(); val b=ByteBuffer.wrap(raw)
    b.putInt(53,1); b.putLong(raw.size-13,Sandbox.DAY_TICKS/2)
    val crc=CRC32().apply{update(raw,0,raw.size-4)}; b.putInt(raw.size-4,crc.value.toInt())
    val loaded=Sandbox.decode(raw)
    val surface=(1..18).first{loaded.tile(2,it)==Tile.MOSS}
    val y=surface-2
    check(loaded.place(2,y,Tile.LUMEN))
    val found=MirrorMoths.nearby(loaded)
    check(found.any{it.lanternX==2 && it.lanternY==y})
    check(found==MirrorMoths.nearby(Sandbox.decode(loaded.encode())))
    check(loaded.mine(2,y) && MirrorMoths.nearby(loaded).none{it.lanternX==2 && it.lanternY==y})
    println("Mirror Moths: bounded ring/reversal, shelter, real lamp placement/removal and deterministic save replay passed")
}
