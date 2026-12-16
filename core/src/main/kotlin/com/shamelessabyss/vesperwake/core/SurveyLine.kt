package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

data class SurveyLine(val alcoveX:Int, val alcoveY:Int, val oreX:Int, val oreY:Int)

/** A placed lamp reveals natural ore near a roofed seat. It is a bearing, not a route. */
fun Sandbox.surveyLine(cx:Int, cy:Int):SurveyLine? = scanSurveyLine(cx,cy,::tile,::isPlacedLumen)

internal fun scanSurveyLine(cx:Int, cy:Int, tile:(Int,Int)->Tile, placed:(Int,Int)->Boolean):SurveyLine? {
    if(cx !in -999980..999980 || cy !in -80..112) return null
    forEachManhattanOffset(0,8) outer@{ dx,dy ->
        val x=cx+dx; val y=cy+dy
        if(tile(x,y)!=Tile.AIR || tile(x+1,y)!=Tile.AIR ||
            (tile(x,y-1)==Tile.AIR && tile(x,y-2)==Tile.AIR) ||
            (tile(x+1,y-1)==Tile.AIR && tile(x+1,y-2)==Tile.AIR) ||
            tile(x,y+1)==Tile.AIR || tile(x+1,y+1)==Tile.AIR) return@outer
        var chosen=false
        lamp@ for(ly in -2..2) for(lx in -2..2) {
            if(abs(lx)+abs(ly)<=2 && placed(x+lx,y+ly) && tile(x+lx,y+ly)==Tile.LUMEN) {
                chosen=true; break@lamp
            }
        }
        if(!chosen) return@outer
        forEachManhattanOffset(1,4) { ox,oy ->
            val tx=x+ox; val ty=y+oy
            if(tile(tx,ty)==Tile.LUMEN && !placed(tx,ty)) return SurveyLine(x,y,tx,ty)
        }
    }
    return null
}
