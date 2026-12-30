package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkMiningReceipts() {
    val world=Sandbox.begin(6L)
    repeat(9) { world.tick(Input(1)) }
    val x=floor(world.x).toInt()
    val cell=ToolRay.Cell(x,8)
    val before=world.count(Tile.MOSS)
    check(x==-2 && world.tile(x,8)==Tile.MOSS)
    val need=world.requiredMiningTicks(Tile.MOSS)
    var receipt:MiningReceipt?=null
    repeat(need) { step ->
        world.tick()
        check(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine==cell)
        val action=world.workMine(cell.x,cell.y)
        val earned=MiningReceipt.read(Tile.MOSS,action,world.clockTicks,5,12)
        if(step+1<need) {
            check(action==MineResult.WORKING && earned==null && world.count(Tile.MOSS)==before)
            val repeated=world.workMine(cell.x,cell.y)
            check(repeated==MineResult.ALREADY_WORKED && MiningReceipt.read(Tile.MOSS,repeated,world.clockTicks,5,12)==null)
        } else {
            check(action==MineResult.MINED && world.count(Tile.MOSS)==before+1)
            receipt=earned
        }
    }
    val result=checkNotNull(receipt)
    val t=world.clockTicks
    check(result.label(t,5,12)=="Mined Moss · +1" && result.label(t+71,5,12)=="Mined Moss · +1")
    for(at in listOf(-1L,t-1,t+72,Long.MAX_VALUE)) check(result.label(at,5,12)==null)
    check(result.label(t,6,12)==null && result.label(t,5,13)==null)
    for(outcome in MineResult.entries) if(outcome!=MineResult.MINED)
        check(MiningReceipt.read(Tile.EARTH,outcome,t,5,12)==null)
    check(MiningReceipt.read(Tile.BEDROCK,MineResult.MINED,t,5,12)==null)
    check(MiningReceipt.cut(0)==null && MiningReceipt.cut(-1)==null)
    check(MiningReceipt.cut(5)=="Mined Moss · +5")
    check(MiningReceipt.read(Tile.MOSS,MineResult.MINED,t,5,12,0)==null)
    check(MiningReceipt.read(Tile.MOSS,MineResult.WORKING,t,5,12,2)==null)
    val two=checkNotNull(MiningReceipt.read(Tile.MOSS,MineResult.MINED,t,5,12,2))
    check(two.label(t,5,12)=="Mined Moss · +2" && two.label(t+72,5,12)==null)
    val mixed=checkNotNull(MiningReceipt.read(Tile.EARTH,MineResult.MINED,t,5,12,1))
    check(mixed.label(t,5,12)=="Mined Earth · +1 · Moss +1")
    val nearLimit=checkNotNull(MiningReceipt.read(Tile.LUMEN,MineResult.MINED,Long.MAX_VALUE-3,5,12))
    check(nearLimit.label(Long.MAX_VALUE,5,12)=="Mined Lumen · +1")
    println("MINING_RECEIPT_PASS: one earned Moss, no receipt for repeat or refusal, strict lifetime and input identity")
}
