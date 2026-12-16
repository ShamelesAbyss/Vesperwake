package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkAutoHop() {
    fun ground(w:Sandbox,x:Int)=(1..18).first { w.tile(x,it)==Tile.MOSS }
    val seed=(0L..1024L).first { k -> val w=Sandbox(k); val g=ground(w,0); (1..4).all { ground(w,it)==g } }
    fun stock():Sandbox {
        val w=Sandbox(seed); repeat(35){w.tick()}
        val data=w.encode(); val b=ByteBuffer.wrap(data)
        b.putInt(49,8) // valid stock-only fixture; terrain and spawn are untouched
        val crc=CRC32().apply { update(data,0,data.size-4) }
        b.putInt(data.size-4,crc.value.toInt())
        return Sandbox.decode(data)
    }
    fun bump(roof:Boolean):Sandbox {
        val w=stock(); val level=ground(w,0)
        for(x in 1..4) check(w.place(x,level-1,Tile.STONE))
        if(roof) check(w.place(1,level-3,Tile.STONE))
        repeat(10){ w.tick(Input(moveAxis=1.0)) }
        return w
    }
    val w=bump(false); val base=ground(w,0)
    val before=w.encode(); val helper=AutoHop()
    check(!helper.request(w,1.0,toolActive=true) && before.contentEquals(w.encode()))
    check(helper.request(w,1.0,false) && before.contentEquals(w.encode()))
    check(!helper.request(w,1.0,false))
    check(!helper.request(w,0.0,false) && helper.request(w,1.0,false))
    w.tick(Input(jump=true,moveAxis=1.0))
    repeat(28){ w.tick(Input(moveAxis=1.0)) }
    check(w.x>2 && w.y<base-1.0)
    check(!AutoHop().request(bump(true),1.0,false))
    val gap=stock(); val gapY=ground(gap,1)
    check(gap.mine(1,gapY))
    check(!AutoHop().request(gap,1.0,false))
    check(!AutoHop().request(stock(),Double.NaN,false))
    check(floor(Sandbox.decode(before).x)==0.0)
    println("Single-step assist: successful jump, no roof or gap jump, no tool reentry, immutable v3 passed")
}
