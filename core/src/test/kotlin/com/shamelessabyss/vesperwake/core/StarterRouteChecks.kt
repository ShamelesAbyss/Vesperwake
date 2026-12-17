package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** Deterministic tutorial-route evidence; no grant, save staging, editor, or hidden tile action. */
object StarterRouteChecks {
    @JvmStatic fun main(args:Array<String>) { run().forEach(::println) }
    fun run(keepOreForCamp:Boolean=false):List<String> {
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
        fun gear(tile:Tile)=SurveyorGear.read(tile,world.ownsMossboundPick,world.count(tile))
        val actualOwnedBefore=world.encode()
        check(gear(Tile.AIR)==SurveyorGear.FIELD_PICK && gear(Tile.EARTH)==SurveyorGear.EARTH &&
            gear(Tile.MOSS)==SurveyorGear.MOSS && gear(Tile.STONE)==SurveyorGear.EMPTY &&
            world.encode().contentEquals(actualOwnedBefore))

        check(BackpackCatalog.read(world).formula("press-stone")?.maxBatch==2)
        check(world.craft(Recipe.PRESS_STONE,2))
        check(world.count(Tile.STONE)==2 && world.count(Tile.EARTH)==0)
        check(world.craftMossboundPick())
        check(world.count(Tile.MOSS)==0 && world.count(Tile.STONE)==0)
        check(BackpackCatalog.read(world).equippedPick==BackpackCatalog.Tool.MOSSBOUND_PICK)
        val actualOwnedAfter=world.encode()
        check(gear(Tile.AIR)==SurveyorGear.MOSSBOUND_PICK && gear(Tile.STONE)==SurveyorGear.EMPTY &&
            gear(Tile.MOSS)==SurveyorGear.EMPTY && gear(Tile.EARTH)==SurveyorGear.EMPTY &&
            gear(Tile.LUMEN)==SurveyorGear.EMPTY && world.encode().contentEquals(actualOwnedAfter))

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
        check(gear(Tile.LUMEN)==SurveyorGear.LUMEN && gear(Tile.STONE)==SurveyorGear.STONE &&
            gear(Tile.AIR)==SurveyorGear.MOSSBOUND_PICK)
        for(mode in listOf(Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN)) {
            check(SurveyorGear.read(mode,true,0)==SurveyorGear.EMPTY)
            check(SurveyorGear.read(mode,true,-1)==SurveyorGear.EMPTY)
        }
        check(SurveyorGear.read(Tile.BEDROCK,true,1)==SurveyorGear.EMPTY)
        println("SURVEYOR_GEAR_PASS: earned field and Mossbound picks, observed equipped stock and empty mode guards")

        milestones.add("Mine stone y=13…17 with 7-tick strokes; earn natural Lumen y=18 in 10 ticks")

        if(keepOreForCamp) {
            returnToSurface(world,null,milestones)
            return milestones+earnedLightKept(world)
        }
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
    private fun returnToSurface(world:Sandbox,lamp:ToolRay.Cell?,log:MutableList<String>) {
        if(lamp!=null) check(lamp==ToolRay.Cell(-2,12) && world.isPlacedLumen(lamp.x,lamp.y))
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

        if(lamp==null) {
            // This branch keeps the mined Lumen for a later camp; take two legal side cuts for steps.
            cut(-3,14,Tile.STONE)
            cut(-3,15,Tile.STONE)
        } else {
            // Aimed at the cell above the light, the generated tool ray still stops at the light.
            // We do not issue Use: this proves occlusion, not that lamps cannot ordinarily be mined.
            val beforeAimedLamp=world.encode()
            val ceiling=ToolRay.trace(world.x,world.y,0.0,-1.0,1.0,world::tile)
            check(ceiling.mine==lamp)
            check(world.encode().contentEquals(beforeAimedLamp) && world.isPlacedLumen(lamp.x,lamp.y))

        }

        // Do not mine the lamp blocking the old shaft. Open enough room for the whole body.
        cut(-1,14,Tile.STONE)
        cut(-1,13,Tile.STONE)
        repeat(9){ world.tick(Input(1)) }
        check(floor(world.x).toInt()==-1)
        waitOn(15)
        if(lamp!=null) checkMothAtCloseRange(Sandbox.decode(world.encode()),lamp,log)

        for(y in 12 downTo 9) cut(-1,y,Tile.EARTH)
        raise(-1,15)
        raise(-1,14)
        cut(-1,8,Tile.MOSS)
        for(floor in 13 downTo 9) raise(-1,floor)

        // Step onto intact natural moss at the same elevation, rather than just hanging in the opening.
        repeat(9){ world.tick(Input(1)) }
        waitOn(8)
        check(floor(world.x).toInt()==0 && world.groundDatum(0)==8 && world.tile(0,8)==Tile.MOSS)
        if(lamp==null) {
            check(supports.size==11)
            check(listOf(Tile.MOSS,Tile.EARTH,Tile.STONE,Tile.LUMEN).map(world::count)==listOf(1,2,0,1))
            check(world.craft(Recipe.PRESS_STONE,1))
            log.add("Returned to intact surface on earned supports at tick ${world.clockTicks}")
            return
        }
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
        checkEavesFromSurface(Sandbox.decode(rebuilt),lamp,log)
    }


    private fun checkMothAtCloseRange(w:Sandbox,lamp:ToolRay.Cell,log:MutableList<String>) {
        while(w.clockTicks<6480) w.tick()
        val rain=MirrorMoths.nearby(w).single()
        check(rain.behavior==MothBehavior.SHELTER && w.weatherAt(lamp.x)==Weather.RAIN)
        val perch=ToolRay.Cell(floor(rain.x).toInt(),floor(rain.y).toInt())
        check(perch==ToolRay.Cell(-1,13) && w.tile(perch.x,perch.y)==Tile.AIR && w.tile(perch.x,perch.y-1)!=Tile.AIR)
        val ray=ToolRay.trace(w.x,w.y,rain.x-w.x,rain.y-w.y,0.0,w::tile)
        check(ray.build==perch)
        val fork=Sandbox.decode(w.encode())
        val needed=fork.requiredMiningTicks(Tile.LUMEN)
        repeat(needed) { i ->
            val extraction=ToolRay.trace(fork.x,fork.y,lamp.x+.5-fork.x,lamp.y+.5-fork.y,1.0,fork::tile)
            check(extraction.mine==lamp)
            check(fork.workMine(lamp.x,lamp.y)==if(i+1==needed) MineResult.MINED else MineResult.WORKING)
            fork.tick()
        }
        check(MirrorMoths.nearby(fork).isEmpty())
        while(w.clockTicks<7200) w.tick()
        val clear=MirrorMoths.nearby(w).single()
        check(clear.behavior==MothBehavior.ORBIT && w.weatherAt(lamp.x)==Weather.CLEAR)
        check(MothShelterSurvey().inspect(w,BeaconBearing.observe(w))==null)
        log.add("Moth route: actual open covered perch during rain; same lamp orbits in clear weather; ray-mined lamp removes sighting")
    }

    private fun checkEavesFromSurface(w:Sandbox,lamp:ToolRay.Cell,log:MutableList<String>) {
        // Keep the earned installation and same player. Actual world clock, no staged rain or edits.
        fun advance(to:Long) {
            check(w.clockTicks<=to)
            while(w.clockTicks<to) w.tick()
        }
        advance(6480)
        check(w.weatherAt(lamp.x)==Weather.RAIN)
        check(MirrorMoths.nearby(w).any { it.lanternX==lamp.x && it.lanternY==lamp.y && it.behavior==MothBehavior.SHELTER })
        val notes=MothShelterSurvey()
        val before=w.encode(); val epoch=w.terrainEpoch
        val old=checkNotNull(notes.inspect(w,BeaconBearing.observe(w)))
        check(notes.page==null && w.encode().contentEquals(before) && w.terrainEpoch==epoch)
        w.tick()
        check(!notes.record(w,old)) // An old survey may not become a new observation.
        val live=checkNotNull(notes.inspect(w,BeaconBearing.observe(w)))
        val read=w.encode()
        check(notes.record(w,live) && notes.page?.title=="Under the Eaves" && !notes.record(w,live))
        check(w.encode().contentEquals(read))
        advance(7200)
        check(w.weatherAt(floor(w.x).toInt())==Weather.RAIN && w.weatherAt(lamp.x)==Weather.CLEAR)
        check(MothShelterSurvey().inspect(w,BeaconBearing.observe(w))==null)
        val unlit=Sandbox.begin(w.seed)
        repeat(6480) { unlit.tick() }
        check(MothShelterSurvey().inspect(unlit,BeaconBearing.observe(unlit))==null)
        log.add("Under the Eaves: earned seed6 lamp SHELTER at tick6480; stale, clear lamp column and no lamp refused, save unchanged by Survey")
    }

    private fun earnedLightKept(w:Sandbox):List<String> {
        var walk=0
        while(w.x<7.35 && walk++<120) w.tick(Input(1,jump=walk in 4..12))
        repeat(25){w.tick()}
        val camp=ToolRay.Cell(4,6); val lamp=ToolRay.Cell(4,5)
        fun centerBuild(cell:ToolRay.Cell):ToolRay.Cell? {
            val dx=cell.x+.5-w.x; val dy=cell.y+.5-w.y
            val strength=(kotlin.math.hypot(dx,dy)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
            check(strength in 0.0..1.0)
            return ToolRay.trace(w.x,w.y,dx,dy,strength,w::tile).build
        }
        check(centerBuild(camp)==camp && w.buildCamp(camp.x,camp.y))
        val unlitBytes=w.encode()
        val hint=checkNotNull(UnlitCampBearing.sample(w))
        check(hint.columns==camp.x-floor(w.x).toInt() && hint.rows==camp.y-floor(w.y).toInt())
        check("not a route" in hint.text && w.encode().contentEquals(unlitBytes))
        val unlitCopy=Sandbox.decode(unlitBytes)
        check(UnlitCampBearing.sample(unlitCopy)==hint)
        val start=Sandbox.begin(w.seed)
        check(UnlitCampBearing.sample(start)==null)
        var calls=0
        check(UnlitCampBearing.around(0,0) { _,_->calls++;false }==null && calls==145)
        check(UnlitCampBearing.around(0,0) { x,y->x==9 && y==0 }==null)
        check(UnlitCampBearing.around(0,0) { x,y->y==0 && kotlin.math.abs(x)==1 }==
            UnlitCampBearing.Hint(-1,0))
        val unsupported=Sandbox.decode(unlitBytes)
        check(unsupported.mine(camp.x+1,camp.y+1) && UnlitCampBearing.sample(unsupported)==null)
        val failed=Sandbox.decode(unlitBytes)
        check(failed.mine(camp.x+1,camp.y) && UnlitCampBearing.sample(failed)==null)

        checkWeatheredInEarned(Sandbox.decode(unlitBytes),camp)
        check(centerBuild(lamp)==lamp && w.place(lamp.x,lamp.y,Tile.LUMEN))
        check(UnlitCampBearing.sample(w)==null && BeaconBearing.sample(w)!=null)
        println("UNLIT_CAMP_BEARING_PASS: earned seed 6 camp, exact signed displacement, reopen, broken camp, lamp exclusion, bounded scan")

        val journal=LightKept(); val encounter=GlassbackEncounter()
        val readOnly=w.encode()
        val instruction=checkNotNull(w.landmarkAt(camp.x,camp.y)).kind
        check(instruction==LandmarkKind.LANTERN_PERCH &&
            "Rest at trail camp from Craft" in instruction.fieldNote &&
            "Stone or Moss, and press Use" in instruction.fieldNote)
        check(journal.phase==LightKept.Phase.SEEK_PERCH && w.encode().contentEquals(readOnly))
        fun rest():Boolean {
            val face=checkNotNull(ToolRay.trace(w.x,w.y,camp.x+1.5-w.x,camp.y+.5-w.y,1.0,w::tile).mine)
            check(face==ToolRay.Cell(camp.x+1,camp.y))
            val animals=Wildlife.nearby(w)
            check(encounter.canPauseAtCamp(w,camp.x,camp.y,animals))
            check(!encounter.restAtCamp(w,camp.x,camp.y,animals))
            return journal.recordAcceptedRest(w,camp.x,camp.y)
        }
        while(w.x>6.8 && walk++<150) w.tick(Input(-1))
        repeat(10){w.tick()}
        check(rest())
        val first=w.clockTicks
        var away=0
        while(journal.phase!=LightKept.Phase.TAKE_BEARING && away++<160) {
            w.tick(Input(1)); journal.observeTravel(w)
        }
        check(journal.phase==LightKept.Phase.TAKE_BEARING && BeaconBearing.observe(w)==null)
        check(journal.journalPage().actionHint.contains("5–12 map tiles"))
        val departed=w.clockTicks
        var home=0
        var observed:BeaconBearing.Observation?=null
        while(w.x>6.8 && home++<160) {
            w.tick(Input(-1)); journal.observeTravel(w)
            if(observed==null) BeaconBearing.observe(w)?.let { sample ->
                check(sample.hint==BeaconBearing.Hint(BeaconBearing.Across.LEFT,BeaconBearing.Depth.ABOVE,BeaconBearing.Range.OUTER))
                check(sample.hint.range.label=="9–12")
                check(journal.observeBearing(w,sample))
                observed=sample
            }
        }
        repeat(12){w.tick()}
        check(rest() && journal.phase==LightKept.Phase.COMPLETE)
        check(first==1245L && departed==1330L && w.clockTicks==1427L)
        return listOf("Earned Light Kept: rest tick $first, departed tick $departed, inspected ${observed?.hint}, completed tick ${w.clockTicks}")
    }
}


