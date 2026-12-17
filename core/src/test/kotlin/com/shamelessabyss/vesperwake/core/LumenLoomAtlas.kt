package com.shamelessabyss.vesperwake.core

import kotlin.math.floor
import kotlin.math.hypot

/** Host-only source experiment. The packed light is the actual engine level, not a color. */
private data class LoomGrid(val name:String,val seed:Long,val x:Int,val y:Int,val packed:List<Int>) {
    val hex:String get()=packed.joinToString("") { it.toString(16).padStart(2,'0') }
}

/** Independent reverse shortest-path oracle; no CaveLight flood state is used here. */
private fun referenceLevel(w:Sandbox,x:Int,y:Int):Int {
    val material=w.tile(x,y)
    if(material==Tile.LUMEN) return 8
    if(material!=Tile.AIR) return 0
    val origin=ToolRay.Cell(x,y)
    val player=ToolRay.Cell(floor(w.x).toInt(),floor(w.y).toInt())
    val pending=ArrayDeque<Pair<ToolRay.Cell,Int>>()
    val seen=hashSetOf(origin)
    pending.add(origin to 0)
    var best=0
    while(pending.isNotEmpty()) {
        val (cell,d)=pending.removeFirst()
        if(cell==player) best=maxOf(best,4-d)
        if(d>=7) continue
        for((nx,ny) in listOf(cell.x-1 to cell.y,cell.x+1 to cell.y,cell.x to cell.y-1,cell.x to cell.y+1)) {
            val next=ToolRay.Cell(nx,ny)
            if(!seen.add(next)) continue
            when(w.tile(nx,ny)) {
                Tile.LUMEN -> best=maxOf(best,8-d-1)
                Tile.AIR -> pending.add(next to d+1)
                else -> Unit
            }
        }
    }
    return best
}

private fun loomGrid(w:Sandbox,name:String,left:Int,top:Int):LoomGrid {
    val lights=CaveLight.sample(w,left,top,4,4)
    val packed=List(16) { i ->
        val x=left+i%4
        val y=top+i/4
        val material=w.tile(x,y)
        val air=material==Tile.AIR
        val sky=air && w.openSkyAboveColumn(x,y)
        val columnAir=air && (-96 until y).all { w.tile(x,it)==Tile.AIR }
        val level=lights.at(x,y)
        check(sky==columnAir && level==referenceLevel(w,x,y) && level in 0..8 && material.ordinal in 0..5)
        val byte=material.ordinal or (if(sky) 8 else 0) or (level shl 4)
        check(byte and 7==material.ordinal && (byte and 8!=0)==sky && byte ushr 4==level)
        byte
    }
    return LoomGrid(name,w.seed,left,top,packed)
}

private fun lumenLoom():List<LoomGrid> {
    val fen=Sandbox.begin(6L)
    repeat(25){fen.tick()}
    val moss=ToolRay.Cell(floor(fen.x).toInt(),8)
    val roof=ToolRay.Cell(0,5)
    val left=minOf(moss.x,roof.x)
    val base=loomGrid(fen,"fen_before_roof",left,5)
    check(fen.tile(moss.x,moss.y)==Tile.MOSS)
    check(ToolRay.trace(fen.x,fen.y,0.0,1.0,1.0,fen::tile).mine==moss)
    check(fen.workMine(moss.x,moss.y)==MineResult.MINED && fen.count(Tile.MOSS)==1)
    val dx=roof.x+.5-fen.x; val dy=roof.y+.5-fen.y
    val reach=(hypot(dx,dy)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
    check(reach in 0.0..1.0 && ToolRay.trace(fen.x,fen.y,dx,dy,reach,fen::tile).build==roof)
    check(fen.place(roof.x,roof.y,Tile.MOSS) && fen.count(Tile.MOSS)==0)
    val packedFen=fen.encode()
    val reopen=Sandbox.decode(packedFen)
    check(reopen.encode().contentEquals(packedFen))
    val after=loomGrid(reopen,"fen_earned_roof",left,5)
    val roofIndex=roof.x-left
    val spent=(moss.y-5)*4+moss.x-left
    check(base.packed.indices.filter { (base.packed[it] and 7)!=(after.packed[it] and 7) }.toSet()==setOf(roofIndex,spent))
    check(base.packed[roofIndex] and 8!=0 && after.packed[roofIndex] and 7==Tile.MOSS.ordinal)
    val below=(1..3).map { row->row*4+roofIndex }
    check(below.any { i ->
        base.packed[i] and 15==8 && after.packed[i] and 15==0
    })

    val steppe=Sandbox.begin(-8L)
    check(steppe.landmarkAt(195,11)?.kind==LandmarkKind.CHIME_ARCH)
    check(steppe.lumenOriginAt(195,11)==LumenOrigin.NATURAL_ORE)
    val arch=loomGrid(steppe,"steppe_chime_arch",194,10)
    check(arch.packed[5]==(Tile.LUMEN.ordinal or 128) && arch.packed[9] ushr 4==7 && arch.packed[9] and 8==0)

    val step=prepareEarnedSwitchback()
    check(step.count(Tile.STONE)==4 && step.buildSwitchbackStep(2,21,-1) && step.count(Tile.STONE)==1)
    val stepBytes=step.encode()
    val reopened=Sandbox.decode(stepBytes)
    val excavation=loomGrid(reopened,"switchback_reopened",0,19)
    check(reopened.encode().contentEquals(stepBytes) &&
        listOf(5,9,10).all { excavation.packed[it] and 7==Tile.STONE.ordinal })
    check(excavation.packed.any { it and 15==0 }) // A real cave AIR cell blocked from crop-external sky.
    return listOf(base,after,arch,excavation)
}

fun checkLumenLoomAtlas() {
    val all=lumenLoom()
    check(all==lumenLoom())
    check(all.flatMap { it.packed }.any { it ushr 4==0 })
    check(all.flatMap { it.packed }.any { it ushr 4==8 })
    check(all.map { it.hex }.distinct().size==4)
    println("LUMEN_LOOM_SOURCE_PASS: 64 live terrain samples, independent light/whole-column sky oracle, earned roof and stair reopen")
}

fun main(args:Array<String>) {
    require(args.size==1 && args[0].matches(Regex("[0-9a-f]{40}"))) { "Pass one declared lowercase full Git commit SHA." }
    println("{")
    println("  \"format\": \"vesperwake-lit-atlas\",")
    println("  \"version\": 1,")
    println("  \"source_commit\": \"${args[0]}\",")
    println("  \"grids\": [")
    println(lumenLoom().joinToString(",\n") { g ->
        "    {\"name\":\"${g.name}\",\"seed\":\"${g.seed}\",\"x\":${g.x},\"y\":${g.y},\"samples\":\"${g.hex}\"}"
    })
    println("  ]")
    println("}")
}
