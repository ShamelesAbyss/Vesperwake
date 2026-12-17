package com.shamelessabyss.vesperwake.core

/** Worker-only admission forecast. Cannot consume materials or authorize a later placement. */
object CampFootprintPreview {
    class View internal constructor(
        val left:ToolRay.Cell,val right:ToolRay.Cell,val status:CampBuildStatus,
        val tick:Long,val terrainEpoch:Long,val playerX:Double,val playerY:Double,
        private val aimX:Double,private val aimY:Double,private val strength:Double,private val generation:Long,
    ) {
        /** Compare only frame-owned values; never query a worker-owned world from Canvas. */
        fun matches(tick:Long,epoch:Long,playerX:Double,playerY:Double,input:MobileIntent,strength:Double,
                    generation:Long):Boolean =
            this.tick==tick && terrainEpoch==epoch && this.playerX==playerX && this.playerY==playerY &&
                input.aimActive && aimX==input.aimX && aimY==input.aimY &&
                this.strength==strength && this.generation==generation
    }

    fun read(world:Sandbox,input:MobileIntent,strength:Double,generation:Long):View? {
        if(generation<0 || !input.aimActive || !strength.isFinite() || strength !in 0.0..1.0) return null
        val x=world.x
        val y=world.y
        val left=ToolRay.trace(x,y,input.aimX,input.aimY,strength,world::tile).build ?:return null
        val right=ToolRay.Cell(left.x+1,left.y)
        return View(left,right,world.campBuildCheck(left.x,left.y),world.clockTicks,world.terrainEpoch,
            x,y,input.aimX,input.aimY,strength,generation)
    }
}
