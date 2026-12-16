package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun main() {
    fun fixture(moss:Int,earth:Int,stone:Int,lumen:Int):Sandbox {
        val encoded=Sandbox.begin(7).encode()
        val b=ByteBuffer.wrap(encoded)
        b.position(41); b.putInt(moss).putInt(earth).putInt(stone).putInt(lumen)
        b.putInt(encoded.size-4,CRC32().apply{update(encoded,0,encoded.size-4)}.value.toInt())
        return Sandbox.decode(encoded)
    }
    fun read(w:Sandbox):BackpackCatalog.Snapshot {
        val b=w.encode(); val snapshot=BackpackCatalog.read(w)
        check(w.encode().contentEquals(b))
        check(snapshot==BackpackCatalog.fromStock(w.count(Tile.EARTH),w.count(Tile.MOSS),w.count(Tile.STONE),
            w.count(Tile.LUMEN),w.ownsMossboundPick))
        return snapshot
    }
    fun status(s:BackpackCatalog.Snapshot,key:String)=checkNotNull(s.formula(key)).status
    val empty=read(Sandbox.begin(7))
    check(empty.materials.map{it.tile}==listOf(Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN))
    check(empty.materials.all{it.count==0 && it.placeable})
    check(empty.material(Tile.AIR)==null && empty.material(Tile.BEDROCK)==null)
    check(empty.formula("PRESS_STONE")==null && empty.formula("invalid")==null)
    check(empty.recipes.all{it.status==BackpackCatalog.Status.NEEDS_INGREDIENTS})
    val kindle=checkNotNull(empty.formula("kindle-lumen"))
    check(kindle.ingredients.map{it.tile}==listOf(Tile.MOSS,Tile.STONE,Tile.LUMEN))
    check(kindle.ingredients.all{it.missing==1} && kindle.outputTile==Tile.LUMEN && kindle.outputQuantity==2)
    val capped=fixture(1,2,Sandbox.MAX_EDITS,Sandbox.MAX_EDITS)
    val report=read(capped)
    check(status(report,"press-stone")==BackpackCatalog.Status.OUTPUT_STACK_FULL)
    check(status(report,"kindle-lumen")==BackpackCatalog.Status.OUTPUT_STACK_FULL)
    val w=fixture(1,2,2,Sandbox.MAX_EDITS-1)
    val before=read(w)
    check(before.equippedPick==BackpackCatalog.Tool.FIELD_PICK)
    check(before.recipes.all{it.status==BackpackCatalog.Status.READY})
    check(w.craftMossboundPick())
    check(read(w).equippedPick==BackpackCatalog.Tool.MOSSBOUND_PICK)
    check(status(read(w),"mossbound-pick")==BackpackCatalog.Status.ALREADY_OWNED)
    check(!w.craftMossboundPick() && before.material(Tile.STONE)?.count==2 && read(w).material(Tile.STONE)?.count==0)
    val k=fixture(1,0,1,Sandbox.MAX_EDITS-1)
    check(status(read(k),"kindle-lumen")==BackpackCatalog.Status.READY)
    check(k.craft(Recipe.KINDLE_LUMEN) && read(k).material(Tile.LUMEN)?.count==Sandbox.MAX_EDITS)
    for(m in 0..1) for(s in 0..2) {
        val candidate=fixture(m,0,s,0)
        check((status(read(candidate),"mossbound-pick")==BackpackCatalog.Status.READY)==candidate.craftMossboundPick())
    }
    check(runCatching{BackpackCatalog.fromStock(-1,0,0,0,false)}.exceptionOrNull() is IllegalArgumentException)
    println("FIELD_PACK_CATALOG_PASS: material stacks, craft blockers, real transactions and save-neutral read")
}
