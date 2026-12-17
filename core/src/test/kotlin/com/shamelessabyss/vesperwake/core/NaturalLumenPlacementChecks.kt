package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import kotlin.math.floor

/** Same earned stock and same save; compare restoring the natural ore with installing a lamp. */
fun checkNaturalLumenPlacementDistinction() {
    val raw=Sandbox.begin(6)
    repeat(9){raw.tick(Input(1))}
    val x=floor(raw.x).toInt()
    check(x==-2)
    for(y in 8..18) {
        val original=when(y){8->Tile.MOSS;in 9..12->Tile.EARTH;in 13..17->Tile.STONE;else->Tile.LUMEN}
        check(raw.tile(x,y)==original)
        val ticks=raw.requiredMiningTicks(original)
        repeat(ticks){n->
            raw.tick()
            check(ToolRay.trace(raw.x,raw.y,0.0,1.0,1.0,raw::tile).mine==ToolRay.Cell(x,y))
            check(raw.workMine(x,y)==if(n+1==ticks) MineResult.MINED else MineResult.WORKING)
        }
    }
    repeat(48){raw.tick()}
    check(raw.count(Tile.LUMEN)==1 && raw.tile(x,18)==Tile.AIR && raw.currentSurveyStep()==SurveyStep.LIGHT)
    val start=raw.encode()
    val ore=ToolRay.Cell(x,18)
    val natural=Sandbox.decode(start)
    check(natural.lumenOriginAt(x,18)==null && natural.placementCheck(x,18,Tile.LUMEN)==PlacementStatus.BODY_OVERLAP)
    val initialEdits=ByteBuffer.wrap(start).getInt(57)
    var jumpAt=0
    repeat(18){n->
        if(jumpAt!=0) return@repeat
        natural.tick(Input(jump=n==0))
        val ray=ToolRay.trace(natural.x,natural.y,0.0,1.0,1.0,natural::tile).build
        if(ray==ore && natural.placementCheck(ray.x,ray.y,Tile.LUMEN)==PlacementStatus.READY) {
            check(natural.placeWithResult(ray.x,ray.y,Tile.LUMEN)==PlacementResult.Placed)
            jumpAt=n+1
        }
    }
    check(jumpAt>0)
    val naturalBytes=natural.encode()
    check(ByteBuffer.wrap(naturalBytes).getInt(57)==initialEdits-1)
    check(natural.count(Tile.LUMEN)==0 && natural.tile(x,18)==Tile.LUMEN && !natural.isPlacedLumen(x,18))
    check(natural.terrainEpoch==1L && natural.currentSurveyStep()!=SurveyStep.DONE && BeaconBearing.sample(natural)==null)
    check(CaveLight.sample(natural,x,18,1,1,placedOnly=true).at(x,18)==0)
    val restored=Sandbox.decode(naturalBytes)
    val restoredOrigin=restored.lumenOriginAt(ore.x,ore.y)
    check(restored.encode().contentEquals(naturalBytes) && restoredOrigin==LumenOrigin.NATURAL_ORE)
    check(ChimeSynthesis.placementCue(Tile.LUMEN,PlacementResult.Placed,restoredOrigin)==GlassCue.PLACE)
    check(BuildCommitText.accepted(Tile.LUMEN,restoredOrigin)?.spoken?.contains("No lamp installed.")==true)

    val installed=Sandbox.decode(start)
    val site=checkNotNull(ToolRay.trace(installed.x,installed.y,0.0,-1.0,1.0,installed::tile).build)
    check(site!=ore && installed.placeWithResult(site.x,site.y,Tile.LUMEN)==PlacementResult.Placed)
    check(installed.count(Tile.LUMEN)==0 && installed.isPlacedLumen(site.x,site.y))
    check(installed.terrainEpoch==1L && installed.currentSurveyStep()==SurveyStep.DONE && BeaconBearing.sample(installed)!=null)
    check(CaveLight.sample(installed,site.x,site.y,1,1,placedOnly=true).at(site.x,site.y)==CaveLight.LUMEN)
    val lampBytes=installed.encode()
    val litOrigin=Sandbox.decode(lampBytes).lumenOriginAt(site.x,site.y)
    check(ByteBuffer.wrap(lampBytes).getInt(57)==initialEdits && litOrigin==LumenOrigin.INSTALLED_LAMP)
    check(ChimeSynthesis.placementCue(Tile.LUMEN,PlacementResult.Placed,litOrigin)==GlassCue.LAMP_SETTLE)
    check(BuildCommitText.accepted(Tile.LUMEN,litOrigin)?.visual=="Placed Lumen")
    check(ChimeSynthesis.placementCue(Tile.LUMEN,PlacementResult.Rejected(PlacementStatus.OCCUPIED),litOrigin)==null)
    println("Seed6 restored natural Lumen ${ore.x},${ore.y} jump tick $jumpAt vs installed ${site.x},${site.y}: save, light, beacon and feedback differ")
}
