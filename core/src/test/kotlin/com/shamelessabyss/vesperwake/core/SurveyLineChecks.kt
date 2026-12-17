package com.shamelessabyss.vesperwake.core
import java.nio.ByteBuffer
import java.util.zip.CRC32
fun checkSurveyLine() {
 checkSyntheticSurveyLine()
 // Keep actual seed-4 terrain and zero inventory; relocate the test player to exercise nearby caves.
 val original=Sandbox(4)
 check(original.surveyLine(2,13)==null)
 val bytes=original.encode()
 val b=ByteBuffer.wrap(bytes)
 b.putDouble(16,4.5).putDouble(24,13.5)
 b.putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
 val world=Sandbox.decode(bytes)
 check(world.count(Tile.LUMEN)==0 && world.currentSurveyStep()==SurveyStep.EARTH)
 fun mine(w:Sandbox,x:Int,y:Int) {
   val needed=w.requiredMiningTicks(w.tile(x,y))
   repeat(needed) { index ->
       val result=w.workMine(x,y)
       check(result==if(index+1==needed) MineResult.MINED else MineResult.WORKING) { "$index: $result; pos=${w.x},${w.y}" }
       w.tick()
   }
 }
 mine(world,0,14)
 check(world.count(Tile.STONE)==0 && world.currentSurveyStep()==SurveyStep.LIGHT)
 check(world.count(Tile.LUMEN)==1 && world.surveyLine(2,13)==null)
 check(world.place(1,12,Tile.LUMEN))
 check(world.count(Tile.LUMEN)==0 && world.currentSurveyStep()==SurveyStep.DONE)
 val restored=Sandbox.decode(world.encode())
 check(restored.currentSurveyStep()==SurveyStep.DONE)
 check(restored.surveyLine(2,13)==SurveyLine(2,13,0,15))
 var realProbes=0
 check(scanSurveyLine(2,13,{ x,y -> realProbes++; restored.tile(x,y) },
   { x,y -> realProbes++; restored.isPlacedLumen(x,y) })==SurveyLine(2,13,0,15))
 check(realProbes==49)
 mine(restored,0,15)
 check(restored.surveyLine(2,13)==null)
 mine(world,1,12)
 check(world.currentSurveyStep()==SurveyStep.LIGHT)
 check(world.surveyLine(2,13)==null)
 println("PASS actual fixed-tick mining, placed light, reload, target and lamp removal; seed 4; relocated valid v3 player fixture")
}

private fun checkSyntheticSurveyLine() {
    val cells=mutableMapOf((0 to 0) to Tile.AIR,(1 to 0) to Tile.AIR,(-1 to 0) to Tile.LUMEN,(0 to 2) to Tile.LUMEN,(0 to 5) to Tile.LUMEN)
    val fixtures=mutableSetOf<Pair<Int,Int>>()
    var reads=0
    fun scan(cx:Int=0,cy:Int=0)=scanSurveyLine(cx,cy,{ x,y -> reads++; cells[x to y]?:Tile.STONE },{x,y -> (x to y) in fixtures})
    check(scan()==null)
    fixtures.add(-1 to 0)
    check(scan()==SurveyLine(0,0,0,2))
    cells[0 to 2]=Tile.AIR
    check(scan()==null)
    cells[0 to 2]=Tile.LUMEN
    cells[-1 to 0]=Tile.AIR
    check(scan()==null)
    cells[-1 to 0]=Tile.LUMEN
    cells[0 to -1]=Tile.AIR
    cells[0 to -2]=Tile.AIR
    check(scan()==null)
    reads=0
    check(scan(9,0)==null && reads<1500)
    reads=0
    check(scan(Int.MAX_VALUE,0)==null && reads==0)
}
