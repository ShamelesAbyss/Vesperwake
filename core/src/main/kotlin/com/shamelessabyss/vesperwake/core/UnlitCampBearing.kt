package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor

/** One local terrain reading for the Survey menu, not a route, visibility, or rest check. */
object UnlitCampBearing {
    const val RADIUS=8

    data class Hint(val columns:Int,val rows:Int) {
        val text:String get() {
            fun displaced(value:Int,unit:String,negative:String,positive:String):String? {
                if(value==0) return null
                val n=abs(value)
                val quantity=if(n==1) unit else unit+"s"
                return "$n $quantity "+if(value<0) negative else positive
            }
            val where=listOfNotNull(displaced(columns,"column","left","right"),
                displaced(rows,"tile","above","below")).joinToString(" and ").ifEmpty { "on this map tile" }
            return "Unlit Trail Camp: stone side $where. Bearing only, not a route. Nearby, choose Rest at trail camp in Fieldwork."
        }
    }

    fun sample(world:Sandbox):Hint? = around(floor(world.x).toInt(),floor(world.y).toInt()) { x,y ->
        world.isCamp(x,y) && !world.isPlacedLumen(x,y-1)
    }

    internal inline fun around(x:Int,y:Int,qualifies:(Int,Int)->Boolean):Hint? {
        if(x !in -999_999..999_999 || y !in -96..127) return null
        forEachManhattanOffset(0,RADIUS) { dx,dy ->
            val tx=x+dx
            val ty=y+dy
            if(tx in -999_999..999_998 && ty in -96..126 && qualifies(tx,ty)) return Hint(dx,dy)
        }
        return null
    }
}
