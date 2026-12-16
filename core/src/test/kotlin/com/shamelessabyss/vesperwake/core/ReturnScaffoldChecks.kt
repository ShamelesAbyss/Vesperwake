package com.shamelessabyss.vesperwake.core
import kotlin.math.floor

fun checkReturnScaffold() {
    val seed=8L; val top=10; val column=0
    for (adaptive in listOf(false,true)) {
        val s=Sandbox.begin(seed)
        check(floor(s.x).toInt()==column && s.tile(column,top)==Tile.MOSS)
        repeat(20){s.tick()}
        fun descend(material:Tile) {
            val aim=checkNotNull(ToolRay.trace(s.x,s.y,0.0,1.0,1.0,s::tile).mine)
            check(aim.x==column && s.tile(aim.x,aim.y)==material)
            val needed=s.requiredMiningTicks(material)
            repeat(needed){ i ->
                check(ToolRay.trace(s.x,s.y,0.0,1.0,1.0,s::tile).mine==aim)
                check(s.workMine(aim.x,aim.y)==if(i+1==needed) MineResult.MINED else MineResult.WORKING)
                s.tick()
            }
            repeat(20){s.tick()}
        }
        descend(Tile.MOSS); repeat(4){descend(Tile.EARTH)}
        check(s.count(Tile.EARTH)==4 && s.tile(column,top+5)==Tile.LUMEN)
        for(floorY in top+5 downTo top+2) {
            val landed=s.y
            check(s.tile(column,floorY)!=Tile.AIR)
            s.tick(Input(jump=true))
            var placed=false
            repeat(14){i ->
                if(!placed && (adaptive || i==9)) {
                    val strengths=if(adaptive) doubleArrayOf(.2,.4,.6,.8,1.0) else doubleArrayOf(1.0)
                    for(a in strengths) {
                        val target=ToolRay.trace(s.x,s.y,0.0,1.0,a,s::tile).build ?: continue
                        if(target.x!=column || s.tile(target.x,target.y+1)==Tile.AIR || target.y<s.y+.72) continue
                        check(target.y==floorY-1)
                        if(s.place(target.x,target.y,Tile.EARTH)) { placed=true; break }
                    }
                }
                s.tick()
            }
            check(placed) { "No supported placement above row $floorY (adaptive: $adaptive)" }
            repeat(34){s.tick()}
            val restoredStep=s.y<landed-.90 && s.y>landed-1.10
            val rainRaisedSurface=floorY==top+2 && s.tile(column,top)==Tile.MOSS && s.y in (top-.74)..(top-.71)
            check((restoredStep || rainRaisedSurface) && s.tile(column,floorY-1)==Tile.EARTH)
        }
        check(s.count(Tile.EARTH)==0 && s.tile(column,top+5)==Tile.LUMEN)
        s.tick(Input(jump=true)); repeat(8){s.tick()}
        repeat(15){s.tick(Input(move=1))}; repeat(35){s.tick()}
        check(s.x>1.4 && s.y<top && s.tile(floor(s.x).toInt(),top)==Tile.MOSS)
        val saved=s.encode()
        check(saved.contentEquals(Sandbox.decode(saved).encode()))
        println("Return scaffold seed=$seed adaptive=$adaptive: x=${s.x}, y=${s.y}, ticks=${s.clockTicks}")
    }
}
