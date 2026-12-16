package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** Deterministic tutorial-route evidence; no grant, save staging, editor, or hidden tile action. */
object StarterRouteChecks {
    @JvmStatic fun main(args:Array<String>) { run().forEach(::println) }
    fun run():List<String> {
        val milestones=ArrayList<String>()
        val world=Sandbox.begin(FirstLightRoute.SEED)
        check(world.clockTicks==0L && !world.ownsMossboundPick)
        check(listOf(Tile.MOSS,Tile.EARTH,Tile.STONE,Tile.LUMEN).all{ world.count(it)==0 })
        val beforeUse=world.encode()
        val emptyAim=checkNotNull(ToolRay.trace(world.x,world.y,0.0,-1.0,1.0,world::tile).build)
        check(world.placementCheck(emptyAim.x,emptyAim.y,Tile.STONE)==PlacementStatus.NO_STOCK)
        check(!world.place(emptyAim.x,emptyAim.y,Tile.STONE))
        check(world.encode().contentEquals(beforeUse)) { "Aiming/failed empty-stock placement modified the expedition" }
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
        // Natural exposed Lumen may be visible and near but isn't a player-installed beacon.
        val beforeNaturalBearing=world.encode()
        val naturalCellDistance=kotlin.math.abs(shaft-floor(world.x).toInt())+
            kotlin.math.abs(18-floor(world.y).toInt())
        check(naturalCellDistance in 1..BeaconBearing.RADIUS)
        check(OreVisibility.glyph(world,CaveLight.sample(world,shaft-2,14,5,7,placedOnly=true),shaft,18))
        check(BeaconBearing.sample(world)==null && world.encode().contentEquals(beforeNaturalBearing))
        milestones.add("Beacon control: exposed natural Lumen at local Manhattan range $naturalCellDistance produced no pulse")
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
        milestones.add("First light set in ${world.clockTicks} fixed ticks; position x=${world.x}, y=${world.y}")
        returnToSurface(replay,lamp,milestones)
        return milestones
    }
    /** A seed-specific shaft shortcut, using standard tool rays and collision-checked supports. */
    private fun returnToSurface(world:Sandbox,lamp:ToolRay.Cell,log:MutableList<String>) {
        check(lamp==ToolRay.Cell(-2,12) && world.isPlacedLumen(lamp.x,lamp.y))
        val supports=ArrayList<Pair<ToolRay.Cell,Tile>>()
        fun waitOn(floor:Int) {
            repeat(48){ world.tick() }
            check(kotlin.math.abs(world.y-(floor-.72))<.11) { "Expected standing on row $floor at y=${world.y}" }
        }
        fun raise(x:Int,floor:Int) {
            val goal=ToolRay.Cell(x,floor-1)
            val material=if(world.count(Tile.STONE)>0) Tile.STONE else Tile.EARTH
            check(world.count(material)>0 && world.tile(goal.x,goal.y)==Tile.AIR)
            // Negative control: the aimed step is not buildable while the body still occupies it.
            val beforeJump=world.encode()
            check(world.placementCheck(goal.x,goal.y,material)==PlacementStatus.BODY_OVERLAP)
            check(!world.place(goal.x,goal.y,material))
            check(world.encode().contentEquals(beforeJump)) { "Denied scaffold consumed stock or edited terrain" }
            // A new grounded jump; commit only the actual aim-selected cell after feet clear it.
            var placed=false
            repeat(30){ i ->
                world.tick(Input(jump=i==0))
                if(!placed && ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).build==goal &&
                    world.placementCheck(goal.x,goal.y,material)==PlacementStatus.READY) {
                    check(world.place(goal.x,goal.y,material))
                    placed=true
                    supports.add(goal to material)
                }
            }
            check(placed) { "Could not place collision-safe step $goal (player=${world.x},${world.y})" }
            waitOn(floor-1)
        }
        fun cut(x:Int,y:Int,expected:Tile) {
            check(world.tile(x,y)==expected)
            val ticks=world.requiredMiningTicks(expected)
            repeat(ticks){ i ->
                world.tick()
                val target=ToolRay.trace(world.x,world.y,x+.5-world.x,y+.5-world.y,1.0,world::tile).mine
                check(target==ToolRay.Cell(x,y)) { "Exit cut target $x,$y obstructed by $target (player=${world.x},${world.y})" }
                check(world.workMine(x,y)==if(i+1==ticks) MineResult.MINED else MineResult.WORKING)
            }
            check(world.tile(x,y)==Tile.AIR)
        }

        waitOn(19)
        for(floor in 19 downTo 16) raise(-2,floor)

        // Aimed at the cell above the light, the generated tool ray still stops at the light.
        // We do not issue Use: this proves occlusion, not that lamps cannot ordinarily be mined.
        val beforeAimedLamp=world.encode()
        val ceiling=ToolRay.trace(world.x,world.y,0.0,-1.0,1.0,world::tile)
        check(ceiling.mine==lamp)
        check(world.encode().contentEquals(beforeAimedLamp) && world.isPlacedLumen(lamp.x,lamp.y))

        // Do not mine the lamp blocking the old shaft. Open enough room for the whole body.
        cut(-1,14,Tile.STONE)
        cut(-1,13,Tile.STONE)
        repeat(9){ world.tick(Input(1)) }
        check(floor(world.x).toInt()==-1)
        waitOn(15)

        for(y in 12 downTo 9) cut(-1,y,Tile.EARTH)
        raise(-1,15)
        raise(-1,14)
        cut(-1,8,Tile.MOSS)
        for(floor in 13 downTo 9) raise(-1,floor)

        // Step onto intact natural moss at the same elevation, rather than just hanging in the opening.
        repeat(9){ world.tick(Input(1)) }
        waitOn(8)
        check(floor(world.x).toInt()==0 && world.groundDatum(0)==8 && world.tile(0,8)==Tile.MOSS)
        check(world.isPlacedLumen(lamp.x,lamp.y))
        check(supports.size==11 && supports.count{it.second==Tile.STONE}==7 && supports.count{it.second==Tile.EARTH}==4)
        val rebuilt=world.encode()
        val reload=Sandbox.decode(rebuilt)
        check(reload.encode().contentEquals(rebuilt) && reload.isPlacedLumen(lamp.x,lamp.y) && reload.ownsMossboundPick)
        check(floor(reload.x).toInt()==0 && reload.tile(0,8)==Tile.MOSS)
        val surfaceX=floor(reload.x).toInt()
        val surfaceY=floor(reload.y).toInt()
        val lampDistance=kotlin.math.hypot(lamp.x+.5-reload.x,lamp.y+.5-reload.y)
        check(lampDistance>ToolRay.MAX_RANGE && reload.surveyLine(surfaceX,surfaceY)==null) {
            "This route did not reproduce the expected no-Survey-Line surface condition"
        }
        val expectedPulse=BeaconBearing.Hint(BeaconBearing.Across.LEFT,BeaconBearing.Depth.BELOW,BeaconBearing.Range.MID)
        val lampManhattan=kotlin.math.abs(lamp.x-surfaceX)+kotlin.math.abs(lamp.y-surfaceY)
        check(lampManhattan==7 && BeaconBearing.sample(reload)==expectedPulse)
        check(reload.encode().contentEquals(rebuilt)) { "Read-only survey queries changed the reloaded expedition" }
        log.add("Survey beacon pulse: left and below, mid range ($lampManhattan Manhattan tiles); not line of sight")
        log.add("Negative controls: no-stock and 11 early placements left byte-exact worlds; aim stops at the lamp")
        log.add("Surface check: no Survey Line from ($surfaceX,$surfaceY); lamp center sits ${"%.2f".format(java.util.Locale.ROOT,lampDistance)} tiles away")
        check(supports.all{ (loc,tile)->reload.tile(loc.x,loc.y)==tile })
        log.add("Climb 11 collision-checked steps (7 earned stone, 4 earned earth); cut around the original lamp")
        log.add("Returned to natural surface (0,8) at tick ${world.clockTicks}, player x=${world.x}, y=${world.y}; installed lamp remains at -2,12")
    }

}


