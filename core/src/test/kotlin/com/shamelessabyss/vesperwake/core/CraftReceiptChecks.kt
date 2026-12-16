package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkCraftReceipts() {
    val cap=Sandbox.MAX_EDITS
    val press=BackpackCatalog.Plan.PRESS_STONE
    val kindle=BackpackCatalog.Plan.KINDLE_LUMEN
    val pick=BackpackCatalog.Plan.MOSSBOUND_PICK
    fun stock(m:Int,e:Int,s:Int,l:Int):Sandbox {
        val bytes=Sandbox.begin(8).encode()
        val b=ByteBuffer.wrap(bytes).position(41).putInt(m).putInt(e).putInt(s).putInt(l)
        b.putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
        return Sandbox.decode(bytes)
    }
    fun reject(g:Sandbox,plan:BackpackCatalog.Plan,n:Int,why:CraftDenial) {
        val b=g.encode(); val epoch=g.terrainEpoch
        check(g.craftWithResult(plan,n)==CraftResult.Rejected(why))
        check(g.encode().contentEquals(b) && g.terrainEpoch==epoch)
    }
    val s=stock(2,6,2,0)
    check(BackpackCatalog.read(s).formula(press.key)?.maxBatch==3)
    check(s.craftWithResult(press,1)==CraftResult.Crafted(press,1))
    reject(s,press,3,CraftDenial.MISSING_INGREDIENTS)
    reject(s,press,Int.MAX_VALUE,CraftDenial.INVALID_QUANTITY)
    reject(s,pick,2,CraftDenial.INVALID_QUANTITY)
    check(s.craftWithResult(pick,1)==CraftResult.Crafted(pick,1))
    reject(Sandbox.decode(s.encode()),pick,1,CraftDenial.ALREADY_OWNED)
    reject(stock(0,0,0,0),pick,1,CraftDenial.MISSING_INGREDIENTS)
    reject(stock(3,0,3,0),kindle,2,CraftDenial.MISSING_INGREDIENTS)
    val catalyst=stock(3,0,3,1)
    check(catalyst.craftWithResult(kindle,3)==CraftResult.Crafted(kindle,3) && catalyst.count(Tile.LUMEN)==4)
    val near=stock(2,0,2,cap-1)
    reject(near,kindle,2,CraftDenial.OUTPUT_STACK_FULL)
    check(near.craftWithResult(kindle,1)==CraftResult.Crafted(kindle,1))
    reject(near,kindle,1,CraftDenial.OUTPUT_STACK_FULL)
    reject(stock(0,1,cap,0),press,1,CraftDenial.MISSING_INGREDIENTS)

    val real=Sandbox.begin(8)
    repeat(20){real.tick()}
    val col=floor(real.x).toInt()
    val top=(0..20).first{real.tile(col,it)==Tile.MOSS}
    fun mine(y:Int) {
        val needed=real.requiredMiningTicks(real.tile(col,y)); check(needed>0)
        repeat(needed){ i ->
            check(real.workMine(col,y)==if(i==needed-1)MineResult.MINED else MineResult.WORKING)
            real.tick()
        }
        repeat(20){real.tick()}
    }
    mine(top); mine(top+1); mine(top+2)
    val saved=real.encode()
    val legacy=Sandbox.decode(saved)
    check(legacy.craft(Recipe.PRESS_STONE,1))
    check(real.craftWithResult(press,1)==CraftResult.Crafted(press,1))
    check(real.encode().contentEquals(legacy.encode()))
    reject(real,press,1,CraftDenial.MISSING_INGREDIENTS)

    var outcomes=0
    for(m in 0..3) for(e in listOf(0,1,2,cap)) for(s0 in listOf(0,1,2,cap-1,cap))
        for(l in listOf(0,1,2,cap-1,cap)) for(plan in BackpackCatalog.Plan.entries) for(n in listOf(0,1,2,3,cap)) {
            val a=stock(m,e,s0,l); val b=Sandbox.decode(a.encode())
            val qty=plan.recipe
            val expected=if(qty!=null)a.craft(qty,n) else n==1 && a.craftMossboundPick()
            val outcome=b.craftWithResult(plan,n)
            check(expected==(outcome is CraftResult.Crafted) && a.encode().contentEquals(b.encode()) &&
                a.terrainEpoch==b.terrainEpoch)
            if(outcome is CraftResult.Rejected)check(outcome.reason!=CraftDenial.UNAVAILABLE)
            outcomes++
        }
    check(outcomes==6000)
    println("Craft receipts: $outcomes exact old/new outcomes, truthful stale stock/cap/ownership and real materials passed")
}
