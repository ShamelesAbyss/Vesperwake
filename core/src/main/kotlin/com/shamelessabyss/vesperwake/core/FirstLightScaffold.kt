package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor

/** One opt-in, local jump/placement check. Not a walking route, never a placement or a reservation. */
object FirstLightScaffold {
    const val MAX_JUMP_TICKS=18
    enum class Observation { OTHER_SEED, SELECT_SUPPORT, NO_STOCK, NOT_ON_FOOTING, JUMP_NOT_OBSERVED,
                             NO_LOCAL_WITNESS, ONE_STEP_WITNESS }
    data class Hint(val observation:Observation,val material:Tile,val observedTick:Long)

    /** Simulation lane, only when explicitly opening guidance. Clones at most one bounded v3 save. */
    fun sample(world:Sandbox,material:Tile):Hint {
        fun result(code:Observation)=Hint(code,material,world.clockTicks)
        if(world.seed!=FirstLightRoute.SEED) return result(Observation.OTHER_SEED)
        if(material!=Tile.EARTH && material!=Tile.STONE) return result(Observation.SELECT_SUPPORT)
        if(world.count(material)==0) return result(Observation.NO_STOCK)
        if(world.clockTicks>Long.MAX_VALUE-MAX_JUMP_TICKS) return result(Observation.NO_LOCAL_WITNESS)
        val x=floor(world.x).toInt()
        val floorY=floor(world.y+.76).toInt()
        val target=ToolRay.Cell(x,floorY-1)
        if(abs(world.y-(floorY-.72))>.04 || world.tile(x,floorY)==Tile.AIR)
            return result(Observation.NOT_ON_FOOTING)
        if(world.placementCheck(target.x,target.y,material)!=PlacementStatus.BODY_OVERLAP)
            return result(Observation.NO_LOCAL_WITNESS)
        val dry=Sandbox.decode(world.encode())
        repeat(MAX_JUMP_TICKS){ i->
            dry.tick(Input(jump=i==0))
            if(i==0 && dry.y>=world.y-.01) return result(Observation.JUMP_NOT_OBSERVED)
            if(dry.tile(x,floorY)!=Tile.AIR &&
                ToolRay.trace(dry.x,dry.y,0.0,1.0,1.0,dry::tile).build==target &&
                dry.placementCheck(target.x,target.y,material)==PlacementStatus.READY)
                return result(Observation.ONE_STEP_WITNESS)
        }
        return result(Observation.NO_LOCAL_WITNESS)
    }
}
