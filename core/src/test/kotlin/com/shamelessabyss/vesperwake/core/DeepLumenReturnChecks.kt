package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** Controlled round-trip proof for one terrain seed, not a safe-route promise. */
fun checkDeepLumenReturn() {
    runDeepLumenReturn(false)
    runDeepLumenReturn(true)
}

private fun runDeepLumenReturn(installBeacon:Boolean) {
    var s=Sandbox.begin(-19)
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
    val installed=if(!installBeacon) null else {
        val wall=checkNotNull(ToolRay.trace(s.x,s.y,1.0,0.0,.5,s::tile).mine)
        check(wall.x==col+1 && wall.y==floor(s.y).toInt() && s.tile(wall.x,wall.y)==Tile.STONE)
        val work=s.requiredMiningTicks(Tile.STONE)
        repeat(work){i->
            check(ToolRay.trace(s.x,s.y,1.0,0.0,.5,s::tile).mine==wall)
            check(s.workMine(wall.x,wall.y)==if(i==work-1) MineResult.MINED else MineResult.WORKING)
            s.tick()
        }
        val lamp=checkNotNull(ToolRay.trace(s.x,s.y,1.0,0.0,.5,s::tile).build)
        check(lamp.x==wall.x && lamp.y==wall.y && s.place(lamp.x,lamp.y,Tile.LUMEN))
        val candle=checkNotNull(BeaconBearing.sample(s))
        check(s.isPlacedLumen(lamp.x,lamp.y) && candle==BeaconBearing.Hint(BeaconBearing.Across.RIGHT,
            BeaconBearing.Depth.SAME_LEVEL,BeaconBearing.Range.NEAR))
        val checkpoint=s.encode(); s=Sandbox.decode(checkpoint)
        check(s.encode().contentEquals(checkpoint) && BeaconBearing.sample(s)==candle)
        lamp
    }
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
    check(s.count(Tile.EARTH)==0 && s.count(Tile.STONE)==(if(installBeacon)1 else 0) &&
        s.count(Tile.LUMEN)==(if(installBeacon)0 else 1))
    val direction=if(s.tile(col+1,top)==Tile.MOSS)1 else -1
    s.tick(Input(jump=true)); repeat(8){s.tick()}
    repeat(11){s.tick(Input(move=direction))}; repeat(35){s.tick()}
    check(floor(s.x).toInt()==col+direction && s.y<top && s.tile(col+direction,top)==Tile.MOSS)
    check(s.count(Tile.LUMEN)==(if(installBeacon)0 else 1) &&
        s.count(Tile.MOSS)==1 && !s.ownsMossboundPick && s.clockTicks==(if(installBeacon)597L else 582L))
    if(installed!=null) {
        repeat(2048){s.tick()}
        check(s.clockTicks==2645L && s.isPlacedLumen(installed.x,installed.y))
        check(BeaconBearing.sample(s)==BeaconBearing.Hint(BeaconBearing.Across.SAME_COLUMN,
            BeaconBearing.Depth.BELOW,BeaconBearing.Range.OUTER))
        println("Beacon retreat: earned side-wall lamp, reload, surface return, and 2,048-tick hold passed (seed -19)")
    } else println("Deep Lumen round trip: seed -19, first natural ore at depth 9, eight supported placements, surface at tick 582")
}
