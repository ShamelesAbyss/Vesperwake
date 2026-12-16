package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.Random
import java.util.zip.CRC32
import kotlin.math.floor

private fun oracle(world:Sandbox,left:Int,top:Int,w:Int,h:Int,placedOnly:Boolean,emitters:List<WispEmitter>):IntArray {
    val startX=left-8; val startY=top-8; val wide=w+16; val high=h+16
    val ground=Array(wide*high){i->world.tile(startX+i%wide,startY+i/wide)}
    val best=IntArray(ground.size)
    fun index(x:Int,y:Int):Int? {
        val ex=x.toLong()-startX; val ey=y.toLong()-startY
        return if(ex in 0L until wide.toLong() && ey in 0L until high.toLong()) ey.toInt()*wide+ex.toInt() else null
    }
    // Solve unweighted shortest AIR distance from each emitter independently, then take max.
    fun from(source:Int,power:Int) {
        val dist=IntArray(ground.size){-1}; val queue=IntArray(ground.size)
        var read=0; var write=1; dist[source]=0; queue[0]=source
        while(read<write) {
            val at=queue[read++]
            best[at]=maxOf(best[at],power-dist[at])
            if(dist[at]+1>=power) continue
            val x=at%wide; val y=at/wide
            fun visit(nx:Int,ny:Int) {
                if(nx !in 0 until wide || ny !in 0 until high) return
                val n=ny*wide+nx
                if(dist[n]!=-1 || ground[n]!=Tile.AIR) return
                dist[n]=dist[at]+1; queue[write++]=n
            }
            visit(x-1,y); visit(x+1,y); visit(x,y-1); visit(x,y+1)
        }
    }
    for(i in ground.indices) if(ground[i]==Tile.LUMEN &&
        (!placedOnly || world.isPlacedLumen(startX+i%wide,startY+i/wide))) from(i,8)
    index(floor(world.x).toInt(),floor(world.y).toInt())?.let{if(ground[it]==Tile.AIR)from(it,4)}
    for(e in emitters) index(e.x,e.y)?.let{if(ground[it]==Tile.AIR)from(it,6)}
    return IntArray(w*h){i->best[(i/w+8)*wide+i%w+8]}
}

fun checkWispLightOracle() {
    var windows=0; var checked=0
    val rng=Random(89021L)
    fun compare(world:Sandbox,left:Int,top:Int,w:Int,h:Int,sources:List<WispEmitter>,mode:Boolean) {
        val expected=oracle(world,left,top,w,h,mode,sources)
        val actual=CaveLight.sample(world,left,top,w,h,mode,sources)
        for(i in expected.indices){
            val x=left+i%w; val y=top+i/w
            check(actual.at(x,y)==expected[i]) { "seed=${world.seed} mode=$mode left=$left top=$top cell=$x,$y sources=$sources expected=${expected[i]} got=${actual.at(x,y)}" }
        }
        windows++; checked+=expected.size
    }
    for(seed in listOf(0L,8L,-19L,Long.MIN_VALUE)) {
        val base=Sandbox.begin(seed)
        val saved=base.encode()
        val bb=ByteBuffer.wrap(saved).putInt(49,1).putInt(53,1)
        bb.putInt(saved.size-4,CRC32().apply{update(saved,0,saved.size-4)}.value.toInt())
        val built=Sandbox.decode(saved)
        val x=floor(built.x).toInt(); val y=floor(built.y).toInt()
        val installed=WispEmitter(x+2,y-2); val solid=WispEmitter(x+1,y-2)
        check(built.place(installed.x,installed.y,Tile.LUMEN))
        check(built.place(solid.x,solid.y,Tile.STONE))
        val player=WispEmitter(x,y); val adjacent=WispEmitter(x+2,y-1)
        check(built.tile(adjacent.x,adjacent.y)==Tile.AIR)
        val real=CaveLight.sample(built,x-4,y-4,10,9,true,listOf(installed,solid))
        check(real.at(installed.x,installed.y)==8 && real.at(solid.x,solid.y)==0)
        val overlap=CaveLight.sample(built,x-4,y-4,10,9,true,listOf(player,adjacent))
        check(overlap.at(player.x,player.y)==6 && overlap.at(adjacent.x,adjacent.y)==7)
        for(g in listOf(base,built)) for(mode in listOf(false,true)) {
            val explicit=listOf(emptyList(),listOf(player),listOf(player,player),listOf(player,adjacent),
                listOf(installed,solid),listOf(adjacent,adjacent),listOf(WispEmitter(x-6,y-2),WispEmitter(x+7,y-2)),
                listOf(WispEmitter(Int.MIN_VALUE,0),WispEmitter(Int.MAX_VALUE,0)))
            for(pair in explicit) compare(g,x-4,y-4,10,9,pair,mode)
            repeat(24) {
                val l=x+rng.nextInt(15)-7; val t=y+rng.nextInt(17)-8
                val w=1+rng.nextInt(12); val h=1+rng.nextInt(11)
                val emit=List(rng.nextInt(3)){WispEmitter(l+rng.nextInt(w+16)-8,t+rng.nextInt(h+16)-8)}
                compare(g,l,t,w,h,emit,mode)
            }
        }
    }
    check(windows==512 && checked==26184)
    println("Independent wisp shortest-path oracle: $windows real-seed windows / $checked cells match")
}
