package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** Only carried Lumen can kindle; a mined installed lamp returns exactly one catalyst. */
fun checkCatalystAcrossLightModes() {
    val earned=Sandbox.begin(6L)
    repeat(9) { earned.tick(Input(1)) }
    val shaft=floor(earned.x).toInt()
    check(shaft==-2)
    fun mine(world:Sandbox,y:Int,direction:Double,kind:Tile) {
        val cell=ToolRay.Cell(shaft,y)
        check(world.tile(shaft,y)==kind)
        val work=world.requiredMiningTicks(kind)
        repeat(work) { step ->
            world.tick()
            check(ToolRay.trace(world.x,world.y,0.0,direction,1.0,world::tile).mine==cell)
            check(world.workMine(shaft,y)==if(step+1==work) MineResult.MINED else MineResult.WORKING)
        }
    }
    for(y in 8..18) {
        val kind=when(y) { 8->Tile.MOSS; in 9..12->Tile.EARTH; in 13..17->Tile.STONE; else->Tile.LUMEN }
        mine(earned,y,1.0,kind)
    }
    repeat(48) { earned.tick() }
    val initial=earned.encode()
    val kindle=BackpackCatalog.Plan.KINDLE_LUMEN
    fun formula(world:Sandbox)=checkNotNull(BackpackCatalog.read(world).formula(kindle.key))
    check(formula(earned).status==BackpackCatalog.Status.READY && formula(earned).maxBatch==1)
    fun rejectMissingCarry(world:Sandbox) {
        check(world.count(Tile.MOSS)==1 && world.count(Tile.STONE)==5 && world.count(Tile.LUMEN)==0)
        val quote=formula(world)
        check(quote.maxBatch==0 && quote.status==BackpackCatalog.Status.NEEDS_INGREDIENTS)
        check(quote.ingredients.filter { it.missing>0 }.map { it.tile to it.missing }==listOf(Tile.LUMEN to 1))
        val before=world.encode()
        val epoch=world.terrainEpoch
        check(world.craftWithResult(kindle,1)==CraftResult.Rejected(CraftDenial.MISSING_INGREDIENTS))
        check(world.encode().contentEquals(before) && world.terrainEpoch==epoch)
    }

    val cast=Sandbox.decode(initial)
    val wisps=LumenWisps()
    check(wisps.launch(cast,0.0,-1.0))
    repeat(30) { cast.tick(); wisps.step(cast) }
    check(wisps.emitters().isNotEmpty() && BeaconBearing.sample(cast)==null)
    rejectMissingCarry(cast)
    repeat(206) { cast.tick(); wisps.step(cast) }
    check(wisps.emitters().isEmpty())
    rejectMissingCarry(Sandbox.decode(cast.encode()))

    val fitted=Sandbox.decode(initial)
    val lamp=checkNotNull(ToolRay.trace(fitted.x,fitted.y,0.0,-1.0,1.0,fitted::tile).build)
    check(lamp.x==shaft && fitted.place(lamp.x,lamp.y,Tile.LUMEN))
    check(fitted.isPlacedLumen(lamp.x,lamp.y) && BeaconBearing.sample(fitted)!=null)
    val reopened=Sandbox.decode(fitted.encode())
    rejectMissingCarry(reopened)
    mine(reopened,lamp.y,-1.0,Tile.LUMEN)
    check(reopened.count(Tile.LUMEN)==1 && BeaconBearing.sample(reopened)==null)
    check(formula(reopened).maxBatch==1 && reopened.craftWithResult(kindle,1)==CraftResult.Crafted(kindle,1))
    check(reopened.count(Tile.MOSS)==0 && reopened.count(Tile.STONE)==4 && reopened.count(Tile.LUMEN)==2)
    check(earned.encode().contentEquals(initial))
    println("KINDLE_CATALYST_CONSERVATION_PASS: Wisp expires without refund; mined lamp returns exactly one carried craft catalyst")
}
