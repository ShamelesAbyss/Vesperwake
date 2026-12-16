package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor
import kotlin.math.abs

fun checkSeededGlassbackCover() {
    fun night(seed:Long,x:Int?=null):Sandbox {
        val start=Sandbox.begin(seed); val raw=start.encode()
        val b=ByteBuffer.wrap(raw)
        if(x!=null) { b.putDouble(16,x+.5); b.putDouble(24,start.groundDatum(x)-.74) }
        b.putLong(raw.size-13,8_000)
        b.putInt(raw.size-4,CRC32().apply{update(raw,0,raw.size-4)}.value.toInt())
        return Sandbox.decode(raw)
    }
    val fixture=(0L..128).firstNotNullOf { seed ->
        val scout=night(seed)
        Wildlife.nearby(scout).filter{it.species==Species.GLASSBACK && it.intent==Intent.GUARD}.firstNotNullOfOrNull { a ->
            val x=a.x-5
            if((x-2..x+6).all{scout.groundDatum(it)==scout.groundDatum(x)}) night(seed,x) else null
        }
    }
    val x=floor(fixture.x).toInt(); val y=fixture.groundDatum(x)
    fun harvest(tx:Int,ty:Int) {
        val n=fixture.requiredMiningTicks(fixture.tile(tx,ty)); check(n>0)
        repeat(n){i ->
            check(fixture.workMine(tx,ty)==if(i+1==n) MineResult.MINED else MineResult.WORKING)
            fixture.tick()
        }
    }
    harvest(x-2,y); harvest(x-2,y+1); harvest(x-2,y+2)
    check(fixture.count(Tile.EARTH)==2)
    val harvested=fixture.encode()
    fun wall(g:Sandbox) {
        check(g.place(x+1,y-1,Tile.EARTH) && g.place(x+1,y-2,Tile.EARTH))
        check(g.tile(x+1,y-1)==Tile.EARTH && g.tile(x+1,y-2)==Tile.EARTH)
    }
    for(whenWall in listOf(-1,0,12)) {
        val g=Sandbox.decode(harvested)
        if(whenWall==0) wall(g)
        val encounter=GlassbackEncounter()
        val first=Wildlife.nearby(g).single { it.species==Species.GLASSBACK && it.intent==Intent.WARN }
        check(abs(g.x-(first.x+.5))<=2.25)
        val bytes=g.encode()
        val initial=encounter.step(g,Wildlife.nearby(g))
        check(initial==if(whenWall==0) EncounterEvent.NONE else EncounterEvent.TELEGRAPH)
        check(g.encode().contentEquals(bytes) && GlassbackEncounter().warning==null && Sandbox.decode(bytes).encode().contentEquals(bytes))
        repeat(GlassbackEncounter.TELL.toInt()){i->
            g.tick()
            if(i+1==whenWall) wall(g)
            if(whenWall==12 && i+1<GlassbackEncounter.TELL.toInt()) check(encounter.warning!=null)
            val next=encounter.step(g,Wildlife.nearby(g))
            val expected=if(i+1==GlassbackEncounter.TELL.toInt()) when(whenWall) {
                -1 -> EncounterEvent.HIT
                12 -> EncounterEvent.CANCELED
                else -> EncounterEvent.NONE
            } else EncounterEvent.NONE
            check(next==expected)
        }
        check(encounter.resolve==if(whenWall==-1)2 else 3)
        check(encounter.warning==null)
    }
    fun clear(sx:Double,sy:Double,ex:Double,ey:Double,rock:Pair<Int,Int>?) =
        GlassbackCover.clear(sx,sy,ex,ey){gx,gy -> if(gx to gy==rock) Tile.STONE else Tile.AIR}
    check(clear(.5,1.5,1.5,.5,null))
    for(rock in listOf(0 to 0,1 to 1)) {
        check(!clear(.5,1.5,1.5,.5,rock) && !clear(1.5,.5,.5,1.5,rock))
    }
    check(clear(.5,.5,5.5,5.5,null) && !clear(.5,.5,5.51,5.5,null))
    check(clear(.5,.5,0.0,.5,-1 to 0) && clear(0.0,.5,.5,.5,-1 to 0))
    check(!clear(.5,.5,1.0,.5,1 to 0) && !clear(1.0,.5,.5,.5,1 to 0))
    check(clear(.5,.5,1.0,1.0,0 to 1) && clear(1.0,1.0,.5,.5,0 to 1))
    println("Glassback cover: open original tell/hit, hidden no tell, mid-warning cover cancels, endpoint/corner reciprocity")
}
