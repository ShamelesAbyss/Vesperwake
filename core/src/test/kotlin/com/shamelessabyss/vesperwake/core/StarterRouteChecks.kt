package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** Deterministic tutorial-route evidence; no grant, save staging, editor, or hidden tile action. */
object StarterRouteChecks {
    @JvmStatic fun main(args:Array<String>) { run().forEach(::println) }
    fun run():List<String> {
        val milestones=ArrayList<String>()
        val world=Sandbox.begin(6)
        check(world.clockTicks==0L && !world.ownsMossboundPick)
        check(listOf(Tile.MOSS,Tile.EARTH,Tile.STONE,Tile.LUMEN).all{ world.count(it)==0 })
        val origin=world.x
        repeat(9){ world.tick(Input(1)) }
        val shaft=floor(world.x).toInt()
        check(shaft==-2 && world.x-origin in .98..1.0)
        milestones.add("Walk right for 9 ticks: x=$origin -> ${world.x}; shaft column=$shaft")

        fun dig(y:Int,expected:Tile) {
            check(world.tile(shaft,y)==expected)
            val needed=world.requiredMiningTicks(expected)
            for(i in 1..needed) {
                world.tick()
                val hit=ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine
                check(hit==ToolRay.Cell(shaft,y)) { "Tool ray blocked before $shaft,$y: world=${world.x},${world.y} hit=$hit" }
                check(world.workMine(shaft,y)==if(i==needed) MineResult.MINED else MineResult.WORKING) {
                    "Unexpected mining cadence at $shaft,$y tick $i/$needed"
                }
            }
            check(world.tile(shaft,y)==Tile.AIR)
        }

        dig(8,Tile.MOSS)
        for(y in 9..12) dig(y,Tile.EARTH)
        check(world.count(Tile.MOSS)==1 && world.count(Tile.EARTH)==4)
        check(BackpackCatalog.read(world).equippedPick==BackpackCatalog.Tool.FIELD_PICK)
        check(BackpackCatalog.read(world).formula("press-stone")?.maxBatch==2)
        check(world.craft(Recipe.PRESS_STONE,2))
        check(world.count(Tile.STONE)==2 && world.count(Tile.EARTH)==0)
        check(world.craftMossboundPick())
        check(world.count(Tile.MOSS)==0 && world.count(Tile.STONE)==0)
        check(BackpackCatalog.read(world).equippedPick==BackpackCatalog.Tool.MOSSBOUND_PICK)
        check(world.requiredMiningTicks(Tile.STONE)==7 && world.requiredMiningTicks(Tile.LUMEN)==10)
        milestones.add("Dig moss y=8 and earth y=9…12; press 2 stone; craft and equip Mossbound Pick")

        for(y in 13..17) dig(y,Tile.STONE)
        check(!world.isPlacedLumen(shaft,18) && world.count(Tile.STONE)==5)
        dig(18,Tile.LUMEN)
        check(world.count(Tile.LUMEN)==1)
        milestones.add("Mine stone y=13…17 with 7-tick strokes; earn natural Lumen y=18 in 10 ticks")

        val lamp=checkNotNull(ToolRay.trace(world.x,world.y,0.0,-1.0,1.0,world::tile).build)
        check(lamp.x==shaft && lamp.y in 8..17)
        check(world.placementCheck(lamp.x,lamp.y,Tile.LUMEN)==PlacementStatus.READY)
        check(world.place(lamp.x,lamp.y,Tile.LUMEN))
        check(world.count(Tile.LUMEN)==0 && world.isPlacedLumen(lamp.x,lamp.y))
        val emitted=CaveLight.sample(world,shaft-2,lamp.y-2,5,5,placedOnly=true)
        check(emitted.at(lamp.x,lamp.y)==CaveLight.LUMEN)
        val bytes=world.encode()
        val replay=Sandbox.decode(bytes)
        check(replay.ownsMossboundPick && replay.isPlacedLumen(lamp.x,lamp.y) && replay.encode().contentEquals(bytes))
        milestones.add("Aim up with full ToolRay; place installed lamp at ${lamp.x},${lamp.y}; save/reopen")
        milestones.add("Completed in ${world.clockTicks} fixed ticks; position x=${world.x}, y=${world.y}")
        return milestones
    }
}

