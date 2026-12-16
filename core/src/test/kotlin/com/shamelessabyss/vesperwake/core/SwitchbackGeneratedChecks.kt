package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import kotlin.math.floor

/** Legitimately earned clouds of candidates; not a controller traversal promise. */
fun checkSwitchbackGeneratedAtomicity() {
    val statusCounts=IntArray(SwitchbackStatus.entries.size)
    val deltas=sortedMapOf<Int,Int>()
    var earnedSeeds=0;var winningSeeds=0;var probeCount=0;var preparedCases=0
    for(seed in -24L..23L) {
        val live=Sandbox.begin(seed)
        repeat(24){live.tick()}
        val shaft=floor(live.x).toInt()
        val datum=live.groundDatum(shaft)
        var extractions=0
        while(extractions<14 && live.count(Tile.STONE)<4){
            val cell=ToolRay.trace(live.x,live.y,0.0,1.0,1.0,live::tile).mine ?:break
            if(cell.x!=shaft || cell.y !in datum..datum+20)break
            val material=live.tile(cell.x,cell.y)
            val cost=live.requiredMiningTicks(material)
            check(cost>0)
            repeat(cost){i->
                live.tick()
                check(ToolRay.trace(live.x,live.y,0.0,1.0,1.0,live::tile).mine==cell)
                check(live.workMine(cell.x,cell.y)==if(i+1==cost) MineResult.MINED else MineResult.WORKING)
            }
            repeat(28){live.tick()}
            extractions++
        }
        if(live.count(Tile.STONE)<Sandbox.SWITCHBACK_STONE_COST)continue
        earnedSeeds++
        val stamp=live.encode()
        val natural=Sandbox.begin(seed)
        val playerX=floor(live.x).toInt();val playerY=floor(live.y).toInt()
        var won=false
        fun trial(from:Sandbox,x:Int,y:Int,d:Int):Boolean {
            val exact=from.encode()
            val g=Sandbox.decode(exact)
            val epoch=g.terrainEpoch;val tick=g.clockTicks
            val status=g.switchbackCheck(x,y,d)
            val positions=setOf(ToolRay.Cell(x,y),ToolRay.Cell(x+d,y),ToolRay.Cell(x+d,y-1))
            check(g.encode().contentEquals(exact) && g.terrainEpoch==epoch)
            val success=g.buildSwitchbackStep(x,y,d)
            check(success==(status==SwitchbackStatus.READY))
            statusCounts[status.ordinal]++;probeCount++
            if(!success){
                check(g.encode().contentEquals(exact) && g.terrainEpoch==epoch)
                return false
            }
            val after=g.encode()
            val epochExpected=epoch+1
            check(g.terrainEpoch==epochExpected && g.clockTicks==tick && g.x==from.x && g.y==from.y)
            check(g.count(Tile.STONE)==from.count(Tile.STONE)-Sandbox.SWITCHBACK_STONE_COST)
            check(listOf(Tile.EARTH,Tile.MOSS,Tile.LUMEN).all{g.count(it)==from.count(it)})
            var expectedDelta=0
            for(cx in x-2..x+2) for(cy in y-4..y+2){
                val before=from.tile(cx,cy);val base=natural.tile(cx,cy)
                val expected=if(ToolRay.Cell(cx,cy) in positions) Tile.STONE else before
                check(g.tile(cx,cy)==expected)
                expectedDelta+=(if(expected!=base)1 else 0)-(if(before!=base)1 else 0)
            }
            val genuineDelta=ByteBuffer.wrap(after).getInt(57)-ByteBuffer.wrap(exact).getInt(57)
            check(expectedDelta==genuineDelta)
            deltas[genuineDelta]=(deltas[genuineDelta]?:0)+1
            val reloaded=Sandbox.decode(after)
            check(reloaded.encode().contentEquals(after))
            check(reloaded.count(Tile.STONE)==g.count(Tile.STONE) && positions.all{reloaded.tile(it.x,it.y)==Tile.STONE})
            return true
        }
        var prepared=false
        for(x in playerX-4..playerX+4) for(y in playerY-3..playerY+3) for(d in listOf(-1,1)) {
            if(trial(live,x,y,d)) won=true
            if(prepared || live.switchbackCheck(x,y,d)!=SwitchbackStatus.OCCUPIED) continue
            val rx=x+d
            val cells=listOf(ToolRay.Cell(x,y),ToolRay.Cell(rx,y),ToolRay.Cell(rx,y-1))
            val block=cells.singleOrNull{live.tile(it.x,it.y)==Tile.STONE} ?:continue
            if(cells.any{it!=block && live.tile(it.x,it.y)!=Tile.AIR} || natural.tile(block.x,block.y)!=Tile.STONE)continue
            if(listOf(ToolRay.Cell(x,y-1),ToolRay.Cell(x,y-2),ToolRay.Cell(rx,y-2),ToolRay.Cell(rx,y-3)).any{live.tile(it.x,it.y)!=Tile.AIR})continue
            val fork=Sandbox.decode(stamp)
            fun ray()=ToolRay.trace(fork.x,fork.y,block.x+.5-fork.x,block.y+.5-fork.y,1.0,fork::tile).mine
            if(ray()!=block)continue
            var mined=false
            val required=fork.requiredMiningTicks(Tile.STONE)
            for(i in 0 until required){
                fork.tick()
                if(ray()!=block)break
                val result=fork.workMine(block.x,block.y)
                check(result==if(i+1==required) MineResult.MINED else MineResult.WORKING)
                if(result==MineResult.MINED)mined=true
            }
            if(!mined || fork.switchbackCheck(x,y,d)!=SwitchbackStatus.READY)continue
            check(trial(fork,x,y,d))
            prepared=true
            preparedCases++
            won=true
        }
        if(won)winningSeeds++
        check(live.encode().contentEquals(stamp))
    }
    println("SWITCHBACK_GENERATED: earnedSeeds=$earnedSeeds winningSeeds=$winningSeeds probes=$probeCount statuses=${SwitchbackStatus.entries.associateWith{statusCounts[it.ordinal]}} canonicalDeltas=$deltas prepared=$preparedCases")
    check(earnedSeeds==48 && winningSeeds>0 && preparedCases>0)
    check(statusCounts[SwitchbackStatus.READY.ordinal]>preparedCases && deltas[1]==preparedCases && (deltas[3]?:0)>0)
    check(statusCounts[SwitchbackStatus.HEADROOM.ordinal]>0 && statusCounts[SwitchbackStatus.BODY_OVERLAP.ordinal]>0)
}
