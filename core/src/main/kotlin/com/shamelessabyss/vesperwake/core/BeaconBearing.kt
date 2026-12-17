package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor

/** Player-built beacons only. A bearing is not a route or a visibility claim. */
object BeaconBearing {
    const val RADIUS=12
    const val NEAR_LIMIT=4
    private const val MID_LIMIT=8
    enum class Across { LEFT, SAME_COLUMN, RIGHT }
    enum class Depth { ABOVE, SAME_LEVEL, BELOW }
    enum class Range(val minimum:Int,val maximum:Int) {
        NEAR(0,NEAR_LIMIT), MID(NEAR_LIMIT+1,MID_LIMIT), OUTER(MID_LIMIT+1,RADIUS);
        val label:String get()="$minimum–$maximum"
    }
    data class Hint(val across:Across,val depth:Depth,val range:Range)
    class Observation internal constructor(val hint:Hint,internal val owner:Sandbox,internal val observerX:Int,
        internal val observerY:Int,internal val sourceX:Int,internal val sourceY:Int,internal val tick:Long,
        internal val epoch:Long)
    fun sample(world:Sandbox):Hint? = if(!world.hasInstalledLumen) null else around(floor(world.x).toInt(),floor(world.y).toInt(),world::isPlacedLumen)
    fun observe(world:Sandbox):Observation? {
        if(!world.hasInstalledLumen) return null
        val x=floor(world.x).toInt(); val y=floor(world.y).toInt()
        return winner(x,y,world::isPlacedLumen){ hint,sx,sy -> Observation(hint,world,x,y,sx,sy,world.clockTicks,world.terrainEpoch) }
    }
    internal fun around(x:Int,y:Int,isInstalled:(Int,Int)->Boolean):Hint? = winner(x,y,isInstalled){hint,_,_->hint}
    private inline fun <T> winner(x:Int,y:Int,isInstalled:(Int,Int)->Boolean,found:(Hint,Int,Int)->T):T? {
        if(x !in -999_999..999_999 || y !in -96..127) return null
        for(r in 0..RADIUS) for(dy in -r..r) {
            val ax=r-abs(dy); val ny=y+dy
            if(ny !in -96..127) continue
            val left=x-ax; val right=x+ax
            val dx=when {
                left in -999_999..999_999 && isInstalled(left,ny) -> -ax
                ax>0 && right in -999_999..999_999 && isInstalled(right,ny) -> ax
                else -> continue
            }
            val hint=Hint(when{dx<0->Across.LEFT;dx>0->Across.RIGHT;else->Across.SAME_COLUMN},
                when{dy<0->Depth.ABOVE;dy>0->Depth.BELOW;else->Depth.SAME_LEVEL},
                when{r<=NEAR_LIMIT->Range.NEAR;r<=MID_LIMIT->Range.MID;else->Range.OUTER})
            return found(hint,x+dx,ny)
        }
        return null
    }
}
