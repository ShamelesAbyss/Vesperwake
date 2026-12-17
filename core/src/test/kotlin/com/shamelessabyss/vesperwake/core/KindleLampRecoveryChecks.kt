package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkKindleLampRecoveryAtCap() {
    val cap=Sandbox.MAX_EDITS
    val raw=Sandbox.begin(8).encode()
    // v3 inventory fields: Moss, Earth, Stone, Lumen. Only the starting stock is synthetic.
    val b=ByteBuffer.wrap(raw).position(41).putInt(2).putInt(0).putInt(2).putInt(cap-1)
    b.putInt(raw.size-4,CRC32().apply{update(raw,0,raw.size-4)}.value.toInt())
    var g=Sandbox.decode(raw)
    repeat(20){g.tick()}
    val x=floor(g.x).toInt()
    val y=floor(g.y).toInt()-2
    check(g.placeWithResult(x,y,Tile.LUMEN)==PlacementResult.Placed && g.isPlacedLumen(x,y))
    check(g.count(Tile.LUMEN)==cap-2 && g.maxCraftBatch(Recipe.KINDLE_LUMEN)==2)
    val epoch=g.terrainEpoch
    check(g.craftWithResult(BackpackCatalog.Plan.KINDLE_LUMEN,2)==CraftResult.Crafted(BackpackCatalog.Plan.KINDLE_LUMEN,2))
    check(g.count(Tile.LUMEN)==cap && g.terrainEpoch==epoch && g.count(Tile.MOSS)==0 && g.count(Tile.STONE)==0)
    val cached=CaveLightWindow(placedOnly=true)
    check(cached.sample(g,x,y,1,1).at(x,y)==CaveLight.LUMEN)
    val full=g.encode()
    g=Sandbox.decode(full)
    check(g.encode().contentEquals(full) && g.isPlacedLumen(x,y) && g.count(Tile.LUMEN)==cap)
    val cell=ToolRay.Cell(x,y)
    check(ToolRay.trace(g.x,g.y,0.0,-1.0,1.0,g::tile).mine==cell)
    check(g.workMine(cell.x,cell.y)==MineResult.STOCK_LIMIT && g.miningProgress==0)
    check(g.encode().contentEquals(full) && g.isPlacedLumen(x,y))
    check(g.place(x+2,y,Tile.LUMEN) && g.count(Tile.LUMEN)==cap-1)
    val progress=g.requiredMiningTicks(Tile.LUMEN)
    repeat(progress) { i ->
        check(ToolRay.trace(g.x,g.y,0.0,-1.0,1.0,g::tile).mine==cell)
        check(g.workMine(cell.x,cell.y)==if(i==progress-1) MineResult.MINED else MineResult.WORKING)
        g.tick()
    }
    check(g.count(Tile.LUMEN)==cap && !g.isPlacedLumen(x,y) && g.isPlacedLumen(x+2,y))
    val field=cached.sample(g,x,y,3,1)
    check(g.tile(x,y)==Tile.AIR && field.at(x,y)<CaveLight.LUMEN && field.at(x+2,y)==CaveLight.LUMEN)
    val final=g.encode()
    check(Sandbox.decode(final).encode().contentEquals(final))
    println("Kindle full-stack lamp recovery: two crafts, byte-neutral stock-limit rejection, all $progress mining ticks, lamp provenance and reload conserved")
}
