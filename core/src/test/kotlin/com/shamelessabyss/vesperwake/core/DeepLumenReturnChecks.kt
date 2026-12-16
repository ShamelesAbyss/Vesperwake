package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** Controlled round-trip proof for one terrain seed, not a safe-route promise. */
fun checkDeepLumenReturn() {
    val s=Sandbox.begin(-19)
    val col=floor(s.x).toInt()
    val top=(-16..32).first{s.tile(col,it)==Tile.MOSS}
    check(col== -1 && top==4)
    repeat(20){s.tick()}
    val materials=mutableListOf<Tile>()
    while(s.count(Tile.LUMEN)==0) {
        check(materials.size<12)
        val target=checkNotNull(ToolRay.trace(s.x,s.y,0.0,1.0,1.0,s::tile).mine)
        check(target.x==col && target.y in top..top+12)
        val tile=s.tile(target.x,target.y)
        val work=s.requiredMiningTicks(tile)
        check(work>0)
        repeat(work){i->
            check(ToolRay.trace(s.x,s.y,0.0,1.0,1.0,s::tile).mine==target)
            check(s.workMine(target.x,target.y)==if(i==work-1) MineResult.MINED else MineResult.WORKING)
            s.tick()
        }
        materials.add(tile)
        repeat(20){s.tick()}
    }
    check(materials==listOf(Tile.MOSS,Tile.EARTH,Tile.EARTH,Tile.EARTH,Tile.EARTH,
        Tile.STONE,Tile.STONE,Tile.STONE,Tile.STONE,Tile.LUMEN))
    check(s.count(Tile.STONE)==4 && s.count(Tile.EARTH)==4 && !s.ownsMossboundPick)
    check(s.tile(col,top+9)==Tile.AIR && floor(s.y+.76).toInt()==top+10 && s.clockTicks==323L)
    val placements=mutableListOf<Pair<Int,Int>>()
    repeat(4){flight->
        val start=s.y
        val footing=top+10-flight*2
        s.tick(Input(jump=true))
        repeat(18){i->
            val desired=footing-(placements.size%2)-1
            if(placements.size<2*(flight+1) && s.y+.72<=desired) {
                for(strength in listOf(.2,.4,.6,.8,1.0)) {
                    val t=ToolRay.trace(s.x,s.y,0.0,1.0,strength,s::tile).build?:continue
                    if(t.x!=col || t.y!=desired || s.tile(t.x,t.y+1)==Tile.AIR) continue
                    val material=if(placements.size%2==0)Tile.STONE else Tile.EARTH
                    if(s.place(t.x,t.y,material)) { placements.add(t.y to i+1); break }
                }
            }
            s.tick()
        }
        check(placements.size==2*(flight+1))
        repeat(32){s.tick()}
        check(start-s.y in 1.9..2.1)
    }
    check(placements.map{it.first}==(13 downTo 6).toList() &&
        placements.map{it.second}==List(4){listOf(4,10)}.flatten())
    check(s.count(Tile.EARTH)==0 && s.count(Tile.STONE)==0 && s.count(Tile.LUMEN)==1)
    val direction=if(s.tile(col+1,top)==Tile.MOSS)1 else -1
    s.tick(Input(jump=true)); repeat(8){s.tick()}
    repeat(11){s.tick(Input(move=direction))}; repeat(35){s.tick()}
    check(floor(s.x).toInt()==col+direction && s.y<top && s.tile(col+direction,top)==Tile.MOSS)
    check(s.count(Tile.LUMEN)==1 && s.count(Tile.MOSS)==1 && !s.ownsMossboundPick && s.clockTicks==582L)
    println("Deep Lumen round trip: seed -19, first natural ore at depth 9, eight supported placements, surface at tick 582")
}
