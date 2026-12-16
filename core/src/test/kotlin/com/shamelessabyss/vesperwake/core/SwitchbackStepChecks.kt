package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.floor

fun checkEarnedSwitchbackStep() {
    val w=Sandbox.begin(-117L)
    repeat(40){w.tick()}
    val launchPhysics=w.x
    fun earn(cell:ToolRay.Cell,vertical:Boolean=false) {
        val tile=w.tile(cell.x,cell.y)
        val cost=w.requiredMiningTicks(tile)
        check(cost>0)
        repeat(cost){i->
            w.tick()
            val dx=if(vertical) 0.0 else cell.x+.5-w.x
            val dy=if(vertical) 1.0 else cell.y+.5-w.y
            check(ToolRay.trace(w.x,w.y,dx,dy,1.0,w::tile).mine==cell)
            check(w.workMine(cell.x,cell.y)==if(i+1==cost) MineResult.MINED else MineResult.WORKING)
        }
    }
    for(y in 9..16){earn(ToolRay.Cell(3,y),true);repeat(45){w.tick()}}
    check(launchPhysics==3.5 && floor(w.y+.76).toInt()==22 && w.count(Tile.STONE)==3)
    val lower=ToolRay.Cell(2,21); val upper=ToolRay.Cell(1,20)
    check(w.tile(1,21)==Tile.STONE && w.switchbackCheck(lower.x,lower.y,-1)==SwitchbackStatus.OCCUPIED)
    earn(ToolRay.Cell(1,21))
    check(w.count(Tile.STONE)==4 && w.count(Tile.MOSS)==1)
    check(ToolRay.trace(w.x,w.y,-1.0,.4,0.0,w::tile).build==lower)
    val ready=w.encode()
    val epoch=w.terrainEpoch
    check(w.switchbackCheck(lower.x,lower.y,-1)==SwitchbackStatus.READY && w.encode().contentEquals(ready))
    check(w.buildSwitchbackStep(lower.x,lower.y,-1))
    check(w.count(Tile.STONE)==1 && w.terrainEpoch==epoch+1 && w.count(Tile.MOSS)==1)
    check(w.tile(2,21)==Tile.STONE && w.tile(1,21)==Tile.STONE && w.tile(1,20)==Tile.STONE)
    val built=w.encode()
    val resumed=Sandbox.decode(built)
    check(resumed.encode().contentEquals(built) && resumed.count(Tile.STONE)==1)
    check(ByteBuffer.wrap(built).getInt(57)==ByteBuffer.wrap(ready).getInt(57)+1)
    fun walk(g:Sandbox,goal:Double,hop:Boolean) {
        repeat(31){i->g.tick(Input(jump=hop&&i==0,moveAxis=((goal-g.x)/.11).coerceIn(-1.0,1.0)))}
        repeat(30){g.tick()}
        check(abs(g.x-goal)<.000001)
    }
    fun visit(goal:Double,hop:Boolean,floorY:Int) {
        walk(w,goal,hop);walk(resumed,goal,hop)
        check(abs(w.y-(floorY-.72))<.01 && w.encode().contentEquals(resumed.encode()))
    }
    visit(2.5,true,21)
    visit(1.5,true,20)
    visit(2.5,false,21)
    visit(3.5,false,22)
    check(w.count(Tile.STONE)==1)
    check(upper==ToolRay.Cell(1,20))

    fun denied(g:Sandbox,result:SwitchbackStatus,x:Int=2,y:Int=21,d:Int=-1) {
        val before=g.encode();val e=g.terrainEpoch
        check(g.switchbackCheck(x,y,d)==result)
        check(!g.buildSwitchbackStep(x,y,d) && g.terrainEpoch==e && g.encode().contentEquals(before))
    }
    denied(Sandbox.decode(ready),SwitchbackStatus.INVALID_DIRECTION,d=0)
    denied(Sandbox.decode(ready),SwitchbackStatus.OUT_OF_REACH,Int.MAX_VALUE,Int.MIN_VALUE,1)
    val overlap=Sandbox.decode(ready);walk(overlap,2.5,false)
    denied(overlap,SwitchbackStatus.BODY_OVERLAP)
    val overhead=Sandbox.decode(ready);check(overhead.place(1,18,Tile.MOSS))
    denied(overhead,SwitchbackStatus.HEADROOM)
    val lowerOverhead=Sandbox.decode(ready);check(lowerOverhead.place(2,19,Tile.MOSS))
    denied(lowerOverhead,SwitchbackStatus.HEADROOM)
    val occupied=Sandbox.decode(ready);check(occupied.place(1,20,Tile.MOSS))
    denied(occupied,SwitchbackStatus.OCCUPIED)
    val unsupported=Sandbox.decode(ready);check(unsupported.mine(2,22))
    denied(unsupported,SwitchbackStatus.UNSUPPORTED)

    val cap=Sandbox.MAX_EDITS
    fun synthetic(raw:ByteArray,editLimit:Int,stock:Int):Sandbox {
        val baseEdits=ByteBuffer.wrap(raw).getInt(57)
        check(editLimit>=baseEdits)
        val end=61+9*baseEdits
        val bytes=ByteArray(raw.size+9*(editLimit-baseEdits))
        val out=ByteBuffer.wrap(bytes)
        out.put(raw,0,end).putInt(57,editLimit).putInt(49,stock)
        repeat(editLimit-baseEdits){i->out.putInt(1000+i).putInt(-80).put(Tile.STONE.ordinal.toByte())}
        out.put(raw,end,raw.size-end-4)
        out.putInt(CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
        return Sandbox.decode(bytes)
    }
    denied(synthetic(ready,ByteBuffer.wrap(ready).getInt(57),2),SwitchbackStatus.NEEDS_STONE)
    denied(synthetic(ready,cap,4),SwitchbackStatus.EDIT_LIMIT)
    val fits=synthetic(ready,cap-1,3)
    check(fits.switchbackCheck(2,21,-1)==SwitchbackStatus.READY)
    check(fits.buildSwitchbackStep(2,21,-1) && fits.terrainEpoch==1L && fits.count(Tile.STONE)==0)
    val capSave=fits.encode()
    check(ByteBuffer.wrap(capSave).getInt(57)==cap && Sandbox.decode(capSave).encode().contentEquals(capSave))

    val flat=Sandbox.begin(2L)
    repeat(25){flat.tick()}
    check(flat.x==.5)
    val ground=flat.groundDatum(0)
    for(side in listOf(-1,1)) {
        val mirrored=synthetic(flat.encode(),0,3)
        check(mirrored.switchbackCheck(side,ground-1,side)==SwitchbackStatus.READY)
        check(mirrored.buildSwitchbackStep(side,ground-1,side))
        check(mirrored.tile(side,ground-1)==Tile.STONE && mirrored.tile(side*2,ground-1)==Tile.STONE &&
            mirrored.tile(side*2,ground-2)==Tile.STONE && mirrored.count(Tile.STONE)==0)
    }
    println("SWITCHBACK_STEP_PASS: earned seed -117 climbed two treads and returned; one canonical restoration at saturated limit; mirror and atomic denials passed")
}

