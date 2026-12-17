package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

/** Test-only staged pose/time; all terrain edits and scored combat use real game rules. */
internal data class GlassbackNativeFixture(val bytes:ByteArray,val target:ToolRay.Cell,val tick:Long)

internal fun glassbackNativeFixture():GlassbackNativeFixture {
    fun surface(w:Sandbox,x:Int)=(-90..90).first { w.tile(x,it)!=Tile.AIR }
    fun stage(seed:Long,tick:Long,x:Int?=null):Sandbox {
        val initial=Sandbox.begin(seed); val bytes=initial.encode(); val b=ByteBuffer.wrap(bytes)
        if(x!=null) { b.putDouble(16,x+.5); b.putDouble(24,surface(initial,x)-.74) }
        b.putLong(bytes.size-13,tick)
        b.putInt(bytes.size-4,CRC32().apply { update(bytes,0,bytes.size-4) }.value.toInt())
        return Sandbox.decode(bytes)
    }
    val scene=(0L..128).firstNotNullOf { seed ->
        val scout=stage(seed,8000)
        Wildlife.nearby(scout).filter { it.species==Species.GLASSBACK && it.intent==Intent.GUARD }
            .firstNotNullOfOrNull { enemy ->
                val x=enemy.x-5
                if((x-2..x+6).all { surface(scout,it)==surface(scout,x) }) stage(seed,7000,x) else null
            }
    }
    val x=floor(scene.x).toInt()
    val ground=surface(scene,x)
    for(y in ground..ground+2) {
        val targetX=x-2; val effort=scene.requiredMiningTicks(scene.tile(targetX,y))
        check(effort>0)
        repeat(effort) { i ->
            check(scene.workMine(targetX,y)==if(i+1==effort) MineResult.MINED else MineResult.WORKING)
            scene.tick()
        }
    }
    val wall=ToolRay.Cell(x+1,ground-1)
    check(scene.count(Tile.EARTH)==2 && scene.dayPhase<.53)
    check(ToolRay.trace(scene.x,scene.y,1.0,.75,.8,scene::tile).build==wall)
    check(scene.placementCheck(wall.x,wall.y,Tile.EARTH)==PlacementStatus.READY)
    return GlassbackNativeFixture(scene.encode(),wall,scene.clockTicks)
}

internal fun verifyGlassbackNativeFixture() {
    val fixture=glassbackNativeFixture()
    for(cover in listOf(false,true)) {
        val game=Sandbox.decode(fixture.bytes)
        val encounter=GlassbackEncounter()
        var previousSample=-1L
        var wildlife=emptyList<Sighting>()
        var tell:StrikeWarning?=null
        var last=EncounterEvent.NONE
        repeat(1000) {
            if(last==EncounterEvent.HIT || last==EncounterEvent.COVERED) return@repeat
            if(cover && tell?.release?.let { game.clockTicks==it-22 }==true) {
                val target=checkNotNull(ToolRay.trace(game.x,game.y,1.0,.75,.8,game::tile).build)
                check(target==fixture.target && game.placeWithResult(target.x,target.y,Tile.EARTH)===PlacementResult.Placed)
            }
            game.tick()
            if(previousSample<0 || game.clockTicks-previousSample>=12) {
                wildlife=Wildlife.nearby(game); previousSample=game.clockTicks
            }
            last=encounter.step(game,wildlife)
            if(last==EncounterEvent.TELEGRAPH) {
                check(tell==null); tell=checkNotNull(encounter.warning)
                check(tell!!.release-game.clockTicks==GlassbackEncounter.TELL)
            }
        }
        val warning=checkNotNull(tell)
        check(game.clockTicks==warning.release && encounter.warning==null)
        check(last==if(cover) EncounterEvent.COVERED else EncounterEvent.HIT)
        check(encounter.resolve==if(cover) 3 else 2)
        check(game.count(Tile.EARTH)==if(cover) 1 else 2)
        println("fixture seed=${game.seed} staged=${fixture.tick} target=${fixture.target} released=${warning.release} result=$last resolve=${encounter.resolve}")
    }
}
fun main()=verifyGlassbackNativeFixture()
