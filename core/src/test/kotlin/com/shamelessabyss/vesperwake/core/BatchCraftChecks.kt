package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

private fun fixture(m:Int,e:Int,s:Int,l:Int):Sandbox {
    val bytes=Sandbox.begin(42).encode(); val b=ByteBuffer.wrap(bytes)
    check(b.getInt(4)==3) { "Fixture stock offset requires the established v3 header" }
    b.position(41); b.putInt(m).putInt(e).putInt(s).putInt(l)
    b.putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    return Sandbox.decode(bytes)
}

fun checkBatchCrafting() {
    val max=Sandbox.MAX_EDITS
    val kindle=Recipe.KINDLE_LUMEN
    val press=Recipe.PRESS_STONE
    val near=fixture(6,0,6,max-2)
    check(near.maxCraftBatch(kindle)==2)
    for(q in listOf(Int.MIN_VALUE,0,3,Int.MAX_VALUE)) {
        val saved=near.encode(); check(!near.craft(kindle,q) && saved.contentEquals(near.encode()))
    }
    check(near.craft(kindle,2) && near.count(Tile.LUMEN)==max && near.count(Tile.MOSS)==4 && near.count(Tile.STONE)==4)
    check(Sandbox.decode(near.encode()).encode().contentEquals(near.encode()))
    val catalyst=fixture(6,0,6,1)
    check(catalyst.craft(kindle,6) && catalyst.count(Tile.LUMEN)==7)
    val none=fixture(6,0,6,0)
    check(!none.craft(kindle,1) && none.maxCraftBatch(kindle)==0)
    val full=fixture(0,6,max-2,0)
    check(full.maxCraftBatch(press)==2 && !full.craft(press,3) && full.count(Tile.EARTH)==6)
    check(full.craft(press,2) && full.count(Tile.EARTH)==2 && full.count(Tile.STONE)==max)
    val mountain=fixture(max,0,max,1)
    check(mountain.maxCraftBatch(kindle)==max-1)
    val mountainStart=mountain.encode()
    check(!mountain.craft(kindle,max) && mountain.encode().contentEquals(mountainStart))
    check(mountain.craft(kindle,max-1) && mountain.count(Tile.LUMEN)==max &&
        mountain.count(Tile.MOSS)==1 && mountain.count(Tile.STONE)==1)
    val quarry=fixture(0,max,0,0)
    check(quarry.maxCraftBatch(press)==max/2 && quarry.craft(press,max/2) &&
        quarry.count(Tile.EARTH)==0 && quarry.count(Tile.STONE)==max/2)
    var checked=0
    for(m in 0..4) for(e in 0..6) for(s in listOf(0,1,4,max-1,max))
        for(l in listOf(0,1,4,max-1,max)) for(r in Recipe.entries) {
            val source=fixture(m,e,s,l)
            val status=BackpackCatalog.read(source)
            check(status==BackpackCatalog.fromStock(e,m,s,l,false))
            val key=if(r==press) "press-stone" else "kindle-lumen"
            check(status.formula(key)?.maxBatch==source.maxCraftBatch(r))
            for(n in 1..5) {
                // Deliberately independent of recipe cost, output and batch capacity code.
                var moss=m; var earth=e; var stone=s; var lumen=l
                var possible=true
                repeat(n) {
                    if(possible) when(r) {
                        Recipe.PRESS_STONE -> if(earth<2 || stone==max) possible=false else { earth-=2; stone++ }
                        Recipe.KINDLE_LUMEN -> if(moss<1 || stone<1 || lumen !in 1 until max) possible=false
                            else { moss--; stone--; lumen++ }
                    }
                }
                val actual=Sandbox.decode(source.encode())
                val before=actual.encode()
                check(actual.craft(r,n)==possible)
                if(possible) check(actual.count(Tile.MOSS)==moss && actual.count(Tile.EARTH)==earth &&
                    actual.count(Tile.STONE)==stone && actual.count(Tile.LUMEN)==lumen)
                else check(actual.encode().contentEquals(before))
                checked++
            }
        }
    check(checked==8750)
    println("Workshop batch crafting: 8750 independent sequential comparisons and atomic cap/catalyst fixtures passed")
}

fun checkStaleWorkshopAdmission() {
    val max=Sandbox.MAX_EDITS
    val w=fixture(0,8,max-3,0)
    val shown=BackpackCatalog.read(w)
    val displayed=checkNotNull(shown.formula("press-stone")).maxBatch
    check(displayed==3)
    check(w.craft(Recipe.PRESS_STONE,2) && w.maxCraftBatch(Recipe.PRESS_STONE)==1)
    val afterEarlierCommand=w.encode()
    check(!w.craft(Recipe.PRESS_STONE,displayed))
    check(afterEarlierCommand.contentEquals(w.encode()))
    check(shown.formula("press-stone")?.maxBatch==3 && BackpackCatalog.read(w).formula("press-stone")?.maxBatch==1)
    check(w.craft(Recipe.PRESS_STONE,1) && w.count(Tile.STONE)==max)
}
