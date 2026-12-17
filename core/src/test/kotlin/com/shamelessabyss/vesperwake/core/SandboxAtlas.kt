package com.shamelessabyss.vesperwake.core

import kotlin.math.floor
import kotlin.math.hypot

/** Small source-linked Vulkan inputs. This test tool is not part of the app or live renderer. */
private data class AtlasGrid(val key:String,val seed:Long,val x:Int,val y:Int,val stage:String,val ids:List<Tile>) {
    init {
        require(key.matches(Regex("[a-z][a-z0-9_]{0,30}")) && stage in setOf("natural","earned-edit"))
        require(x in -999999..999996 && y in -96..124 && ids.size==16)
    }
    val hex:String=ids.joinToString("") { it.ordinal.toString(16).padStart(2,'0') }
}

private fun grid(world:Sandbox,key:String,x:Int,y:Int,stage:String="natural")=
    AtlasGrid(key,world.seed,x,y,stage,List(16) { i->world.tile(x+i%4,y+i/4) })

private fun actualAtlas():List<AtlasGrid> {
    val fen=Sandbox.begin(6L)
    repeat(25) { fen.tick() }
    val moss=ToolRay.Cell(floor(fen.x).toInt(),8)
    val roof=ToolRay.Cell(0,5)
    val left=minOf(moss.x,roof.x)
    check(moss.x in left..left+3 && roof.x in left..left+3)
    val base=grid(fen,"fen_before_roof",left,5)
    check(fen.tile(moss.x,moss.y)==Tile.MOSS)
    check(ToolRay.trace(fen.x,fen.y,0.0,1.0,1.0,fen::tile).mine==moss)
    check(fen.workMine(moss.x,moss.y)==MineResult.MINED && fen.count(Tile.MOSS)==1)
    val dx=roof.x+.5-fen.x
    val dy=roof.y+.5-fen.y
    val reach=(hypot(dx,dy)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
    check(reach in 0.0..1.0 && ToolRay.trace(fen.x,fen.y,dx,dy,reach,fen::tile).build==roof)
    check(fen.place(roof.x,roof.y,Tile.MOSS) && fen.count(Tile.MOSS)==0)
    val saved=fen.encode()
    val reopened=Sandbox.decode(saved)
    check(reopened.encode().contentEquals(saved))
    val built=grid(reopened,"fen_earned_roof",left,5,"earned-edit")
    val spent=(moss.y-base.y)*4+moss.x-base.x
    val added=(roof.y-base.y)*4+roof.x-base.x
    check(spent in 0..15 && added in 0..15 && spent!=added)
    check(base.ids[spent]==Tile.MOSS && built.ids[spent]==Tile.AIR)
    check(base.ids[added]==Tile.AIR && built.ids[added]==Tile.MOSS)
    check(base.ids.indices.filter { base.ids[it]!=built.ids[it] }.toSet()==setOf(spent,added))

    val cave=Sandbox.begin(-117L)
    val cap=grid(cave,"natural_cave_cap",2,16)
    check(cave.tile(3,16)==Tile.STONE && cave.tile(3,18)==Tile.AIR)
    val steppe=Sandbox.begin(-8L)
    check(steppe.landmarkAt(195,11)?.kind==LandmarkKind.CHIME_ARCH)
    check(steppe.lumenOriginAt(195,11)==LumenOrigin.NATURAL_ORE)
    val arch=grid(steppe,"steppe_chime_arch",194,10)
    check(arch.ids[5]==Tile.LUMEN && arch.ids[4]==Tile.STONE && arch.ids[6]==Tile.STONE)
    val all=listOf(base,built,cap,arch)
    check(all.map { it.hex }.toSet().size==4)
    check(all.all { it.hex.length==32 && it.ids.all { tile->tile.ordinal in 0..5 } })
    return all
}

/** Terrain-only lineage from one exact earned seed, without reproducing gameplay rendering. */
private fun actualSwitchbackAtlas():List<AtlasGrid> {
    lateinit var before:AtlasGrid
    val world=prepareEarnedSwitchback {
        before=grid(it,"step_before_cut",0,19,"earned-edit")
    }
    val poised=grid(world,"step_materials_earned",0,19,"earned-edit")
    val spent=Sandbox.SWITCHBACK_STONE_COST
    check(world.count(Tile.STONE)==spent+1)
    val epoch=world.terrainEpoch
    check(world.buildSwitchbackStep(2,21,-1))
    check(world.count(Tile.STONE)==1 && world.terrainEpoch==epoch+1)
    val built=grid(world,"step_built",0,19,"earned-edit")
    val bytes=world.encode()
    val restored=Sandbox.decode(bytes)
    check(restored.encode().contentEquals(bytes))
    val reopened=grid(restored,"step_reopened",0,19,"earned-edit")

    fun changed(a:AtlasGrid,b:AtlasGrid)=a.ids.indices.filter { a.ids[it]!=b.ids[it] }.toSet()
    val dug=(21-19)*4+1
    val treads=setOf((21-19)*4+2,(20-19)*4+1,dug)
    check(changed(before,poised)==setOf(dug) && before.ids[dug]==Tile.STONE && poised.ids[dug]==Tile.AIR)
    check(changed(poised,built)==treads && treads.all { poised.ids[it]==Tile.AIR && built.ids[it]==Tile.STONE })
    check(built.ids==reopened.ids && restored.count(Tile.STONE)==1)
    return listOf(before,poised,built,reopened)
}

fun checkSandboxAtlas() {
    val first=actualAtlas()
    check(first==actualAtlas())
    val switchback=actualSwitchbackAtlas()
    check(switchback==actualSwitchbackAtlas())
    println("SWITCHBACK_ATLAS_HOST_PASS: four earned seed −117 layers, one removed cell, three paid cells, identical reopen")
    println("SANDBOX_ATLAS_HOST_PASS: four real 4×4 grids, exact natural silhouettes, and one earned roof before/after reopen")
}

fun main(args:Array<String>) {
    val switchback=args.firstOrNull()=="--switchback"
    val pin=if(switchback && args.size==2) args[1] else if(args.size==1) args[0] else ""
    require(pin.matches(Regex("[0-9a-f]{40}"))) { "Pass [--switchback] and one declared full Git commit SHA." }
    val grids=if(switchback) actualSwitchbackAtlas() else actualAtlas()
    println("{")
    println("  \"format\": \"vesperwake-terrain-grid\",")
    println("  \"version\": 1,")
    println("  \"source_commit\": \"${pin}\",")
    println("  \"grids\": [")
    println(grids.joinToString(",\n") { grid->
        "    {\"key\":\"${grid.key}\",\"seed\":\"${grid.seed}\",\"x\":${grid.x},\"y\":${grid.y},"+
            "\"stage\":\"${grid.stage}\",\"tiles\":\"${grid.hex}\"}"
    })
    println("  ]")
    println("}")
}
