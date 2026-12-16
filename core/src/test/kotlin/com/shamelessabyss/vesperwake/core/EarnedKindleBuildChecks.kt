package com.shamelessabyss.vesperwake.core

import java.nio.file.Files
import kotlin.math.floor

/** Naturally earned ingredients, actual tool rays and a reopened v3 slot; no stock fixture. */
fun checkEarnedKindleBuildRoundTrip() {
    val g=Sandbox.begin(6)
    repeat(9){g.tick(Input(1))}
    val shaft=floor(g.x).toInt()
    check(shaft==-2)
    for(row in 8..18) {
        val tile=when(row){8->Tile.MOSS; in 9..12->Tile.EARTH; in 13..17->Tile.STONE; else->Tile.LUMEN}
        check(g.tile(shaft,row)==tile && !g.isPlacedLumen(shaft,row))
        val effort=g.requiredMiningTicks(tile)
        repeat(effort){i->
            g.tick()
            check(ToolRay.trace(g.x,g.y,0.0,1.0,1.0,g::tile).mine==ToolRay.Cell(shaft,row))
            check(g.workMine(shaft,row)==if(i+1==effort) MineResult.MINED else MineResult.WORKING)
        }
    }
    repeat(48){g.tick()}
    val recipe=BackpackCatalog.Plan.KINDLE_LUMEN
    fun stock(w:Sandbox)=BackpackCatalog.read(w).materials.associate{it.tile to it.count}
    check(stock(g)==mapOf(Tile.EARTH to 4,Tile.MOSS to 1,Tile.STONE to 5,Tile.LUMEN to 1))
    val preview=checkNotNull(BackpackCatalog.read(g).formula(recipe.key))
    check(preview.status==BackpackCatalog.Status.READY && preview.maxBatch==1)
    val before=g.encode(); val epoch=g.terrainEpoch
    check(g.craftWithResult(recipe,2)==CraftResult.Rejected(CraftDenial.MISSING_INGREDIENTS))
    check(g.encode().contentEquals(before) && g.terrainEpoch==epoch)
    check(g.craftWithResult(recipe,1)==CraftResult.Crafted(recipe,1))
    check(stock(g)==mapOf(Tile.EARTH to 4,Tile.MOSS to 0,Tile.STONE to 4,Tile.LUMEN to 2) && g.terrainEpoch==epoch)
    fun buildRay(w:Sandbox)=checkNotNull(ToolRay.trace(w.x,w.y,0.0,-1.0,1.0,w::tile).build)
    val higher=buildRay(g)
    check(g.placeWithResult(higher.x,higher.y,Tile.LUMEN)==PlacementResult.Placed)
    val first=g.encode()
    check(g.placeWithResult(higher.x,higher.y,Tile.LUMEN)==PlacementResult.Rejected(PlacementStatus.OCCUPIED))
    check(g.encode().contentEquals(first) && g.count(Tile.LUMEN)==1 && g.terrainEpoch==epoch+1)
    val lower=buildRay(g)
    check(lower!=higher && lower.y>higher.y)
    check(g.placeWithResult(lower.x,lower.y,Tile.LUMEN)==PlacementResult.Placed)
    check(g.count(Tile.LUMEN)==0 && g.terrainEpoch==epoch+2)
    val committed=g.encode()
    val dir=Files.createTempDirectory("vw-earned-kindle")
    val slot=WorldSlot.TWO
    val primary=dir.resolve(slot.basename)
    try {
        Files.write(primary,committed)
        val opened=SlotDirectory(dir).open(slot)
        check(opened.mayAutosave && opened.seed==6L)
        val w=checkNotNull(opened.world)
        check(w.encode().contentEquals(committed) && stock(w)==stock(g))
        val light=CaveLightWindow(placedOnly=true).sample(w,shaft-1,higher.y,3,lower.y-higher.y+1)
        check(w.isPlacedLumen(higher.x,higher.y) && w.isPlacedLumen(lower.x,lower.y))
        check(light.at(higher.x,higher.y)==CaveLight.LUMEN && light.at(lower.x,lower.y)==CaveLight.LUMEN)
        val effort=w.requiredMiningTicks(Tile.LUMEN)
        repeat(effort){i->
            w.tick()
            check(ToolRay.trace(w.x,w.y,0.0,-1.0,1.0,w::tile).mine==lower)
            check(w.workMine(lower.x,lower.y)==if(i+1==effort) MineResult.MINED else MineResult.WORKING)
        }
        check(w.count(Tile.LUMEN)==1 && w.isPlacedLumen(higher.x,higher.y) && !w.isPlacedLumen(lower.x,lower.y))
        check(Files.readAllBytes(primary).contentEquals(committed))
    } finally {
        Files.deleteIfExists(primary)
        Files.deleteIfExists(dir)
    }
    println("Earned Kindle/build: seed6 actual ore, strict batch, two ray-built lamps ${higher.y}/${lower.y}, exact v3 open, full mining recovers one")
}
