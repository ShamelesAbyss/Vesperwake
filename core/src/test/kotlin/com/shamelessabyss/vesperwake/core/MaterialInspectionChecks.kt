package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkMaterialInspection(){
    val press=BackpackCatalog.Plan.PRESS_STONE; val kindle=BackpackCatalog.Plan.KINDLE_LUMEN
    val pick=BackpackCatalog.Plan.MOSSBOUND_PICK
    val cap=Sandbox.MAX_EDITS
    val empty=BackpackCatalog.fromStock(0,0,0,0,false)
    fun card(snapshot:BackpackCatalog.Snapshot,tile:Tile,selected:Tile=Tile.AIR)=
        checkNotNull(MaterialInspection.read(snapshot,tile,selected))
    fun plans(links:List<MaterialInspection.RecipeLink>)=links.map{it.formula.plan}
    check(MaterialInspection.read(empty,Tile.AIR,Tile.AIR)==null &&
        MaterialInspection.read(empty,Tile.BEDROCK,Tile.BEDROCK)==null)
    val earth=card(empty,Tile.EARTH,Tile.EARTH)
    check(earth.count==0 && earth.selected && earth.placeable && plans(earth.usedIn)==listOf(press) && earth.producedBy.isEmpty())
    check(earth.usedIn.single().let{it.required==2 && it.netPerCraft == -2 && it.role==MaterialInspection.Role.IN})
    val moss=card(empty,Tile.MOSS)
    check(moss.count==0 && !moss.selected && plans(moss.usedIn)==listOf(kindle,pick) && moss.producedBy.isEmpty())
    val stone=card(empty,Tile.STONE)
    check(plans(stone.usedIn)==listOf(kindle,pick) && plans(stone.producedBy)==listOf(press))
    check(stone.producedBy.single().let{it.produced==1 && it.role==MaterialInspection.Role.OUT})
    val lumen=card(empty,Tile.LUMEN,Tile.LUMEN)
    check(lumen.count==0 && lumen.selected && lumen.links.size==1 && lumen.usedIn.single()==lumen.producedBy.single())
    val catalyst=lumen.links.single()
    check(catalyst.required==1 && catalyst.produced==2 && catalyst.netPerCraft==1 && catalyst.role==MaterialInspection.Role.IN_AND_OUT)
    check(catalyst.formula.status==BackpackCatalog.Status.NEEDS_INGREDIENTS &&
        catalyst.formula.ingredients.single{it.tile==Tile.LUMEN}.missing==1)
    val full=BackpackCatalog.fromStock(2,1,1,cap,true)
    check(card(full,Tile.LUMEN).links.single().formula.status==BackpackCatalog.Status.OUTPUT_STACK_FULL)
    check(card(full,Tile.MOSS).usedIn.single{it.formula.plan==pick}.formula.status==BackpackCatalog.Status.ALREADY_OWNED)
    val ready=BackpackCatalog.fromStock(0,1,1,cap-1,false)
    check(card(ready,Tile.LUMEN).links.single().formula.status==BackpackCatalog.Status.READY)
    for(tile in listOf(Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN)) {
        check(card(empty,tile).let { it.stackCapacity==cap && it.stackRoom==cap })
        for(held in listOf(1,cap-1,cap)) {
            val materialOnly=BackpackCatalog.fromStock(
                if(tile==Tile.EARTH) held else 0,if(tile==Tile.MOSS) held else 0,
                if(tile==Tile.STONE) held else 0,if(tile==Tile.LUMEN) held else 0,false)
            check(card(materialOnly,tile).let { it.count==held && it.stackCapacity==cap && it.stackRoom==cap-held })
        }
    }
    val real=Sandbox.begin(8)
    repeat(20){real.tick()}
    val x=floor(real.x).toInt(); val y=(0..20).first{real.tile(x,it)==Tile.MOSS}
    val old=real.encode()
    val earlier=card(BackpackCatalog.read(real),Tile.MOSS)
    check(real.encode().contentEquals(old) && earlier.count==0)
    check(real.workMine(x,y)==MineResult.MINED)
    val after=real.encode()
    val snapshot=BackpackCatalog.read(real)
    val later=card(snapshot,Tile.MOSS,Tile.MOSS)
    check(later.count==1 && later.selected && earlier.count==0 && later.links.all{it.formula==snapshot.formula(it.formula.plan.key)})
    check(real.encode().contentEquals(after) && later.stackRoom==cap-1)
    println("Material cards: four types, zero stock, exact recipe links/catalyst, owned/full, real Moss and byte-neutral reads")
}
