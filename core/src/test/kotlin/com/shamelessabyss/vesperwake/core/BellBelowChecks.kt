package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkBellBelow() {
    fun surface(w:Sandbox,x:Int)=(1..18).first{w.tile(x,it)==Tile.MOSS}
    val seed=(0L..1024L).first {
        val w=Sandbox.begin(it); val x=floor(w.x).toInt(); val y=surface(w,x)
        (1..4).all{d->surface(w,x+d)==y}
    }
    fun fixture():Pair<Sandbox,BellSite> {
        val a=Sandbox.begin(seed); repeat(30){a.tick()}
        val raw=a.encode(); val b=ByteBuffer.wrap(raw)
        b.putInt(49,1); b.putInt(53,1)
        b.putInt(raw.size-4,CRC32().apply { update(raw,0,raw.size-4) }.value.toInt())
        val w=Sandbox.decode(raw); val x=floor(w.x).toInt(); val y=surface(w,x)-1
        check(w.place(x+4,y,Tile.LUMEN))
        return w to BellSite(x+3,y,x+4)
    }
    val (w,s)=fixture(); val win=BellBelow()
    check(win.begin(w,s)); check(!win.begin(w,s))
    repeat(290){ if(win.active) { w.tick(); win.tick(w,win.view.guardWindow && win.view.remaining==8L) } }
    check(win.view.state==BellState.QUIET && win.view.resonance==0 && win.view.focus==3)
    check(w.count(Tile.STONE)==1 && w.count(Tile.LUMEN)==0)
    val (d,ds)=fixture(); val loss=BellBelow()
    check(loss.begin(d,ds))
    repeat(290){ if(loss.active){d.tick(); loss.tick(d,true)} }
    check(loss.view.state==BellState.RETREATED && loss.view.focus==0 && loss.view.resonance==3)
    val (b,bs)=fixture(); val wall=BellBelow()
    check(wall.begin(b,bs))
    check(b.place(bs.x-2,bs.y,Tile.STONE))
    repeat(42){b.tick();wall.tick(b,false)}
    check(wall.view.state==BellState.BLOCKED && wall.view.focus==3)
    check(b.mine(bs.lampX,bs.y)); b.tick(); check(wall.tick(b,false).state==BellState.DORMANT)
    val (g,gs)=fixture(); val gap=BellBelow()
    check(gap.begin(g,gs)); repeat(2){g.tick()}
    check(gap.tick(g,false).state==BellState.RETREATED && gap.view.focus==3)
    val end=BellBelow(); check(end.begin(g,gs)); end.cancel()
    check(!end.active && end.view.state==BellState.RETREATED)
    val (assist,asite)=fixture(); val accessible=BellBelow()
    check(accessible.begin(assist,asite,24))
    repeat(17){assist.tick();accessible.tick(assist,false)}
    check(!accessible.view.guardWindow)
    assist.tick(); accessible.tick(assist,false)
    check(accessible.view.guardWindow)
    assist.tick(); accessible.tick(assist,true)
    repeat(23){assist.tick();accessible.tick(assist,false)}
    check(accessible.view.state==BellState.STAGGERED && accessible.view.focus==3)
    check(!BellBelow.clearLane({x,_ -> if(x==1)Tile.STONE else Tile.AIR},0,3,0))
    println("Bell Below: timing reflections, held input rejection, actual terrain defense and lamp withdrawal")
}
