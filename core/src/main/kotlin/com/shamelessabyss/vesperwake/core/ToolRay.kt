package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

object ToolRay {
    const val MIN_RANGE=1.5
    const val MAX_RANGE=4.4
    data class Cell(val x:Int,val y:Int)
    data class Targets(val mine:Cell?=null,val build:Cell?=null)
    /** Ordered grid crossings. At a corner, side obstacles block before the diagonal cell. */
    fun trace(x:Double,y:Double,aimX:Double,aimY:Double,strength:Double,tile:(Int,Int)->Tile):Targets {
        if(!x.isFinite() || !y.isFinite() || abs(x)>1_000_000.0 || abs(y)>1_000_000.0 ||
            !aimX.isFinite() || !aimY.isFinite() || !strength.isFinite()) return Targets()
        val maximum=maxOf(abs(aimX),abs(aimY))
        if(maximum<=1e-12) return Targets()
        val rx=aimX/maximum; val ry=aimY/maximum; val norm=hypot(rx,ry)
        val dx=rx/norm; val dy=ry/norm
        val length=MIN_RANGE+(MAX_RANGE-MIN_RANGE)*strength.coerceIn(0.0,1.0)
        var cx=floor(x).toInt(); var cy=floor(y).toInt()
        if(tile(cx,cy)!=Tile.AIR) return Targets()
        val sx=if(dx>0) 1 else if(dx<0) -1 else 0
        val sy=if(dy>0) 1 else if(dy<0) -1 else 0
        val deltaX=if(sx==0) Double.POSITIVE_INFINITY else abs(1.0/dx)
        val deltaY=if(sy==0) Double.POSITIVE_INFINITY else abs(1.0/dy)
        var tx=if(sx==0) Double.POSITIVE_INFINITY else if(sx>0) (cx+1.0-x)/dx else (x-cx)/-dx
        var ty=if(sy==0) Double.POSITIVE_INFINITY else if(sy>0) (cy+1.0-y)/dy else (y-cy)/-dy
        var last:Cell?=null
        fun within(gx:Int,gy:Int):Boolean { val a=gx+.5-x; val b=gy+.5-y; return a*a+b*b<=25.0 }
        fun hit(gx:Int,gy:Int,m:Tile)=Targets(if(m!=Tile.BEDROCK && within(gx,gy)) Cell(gx,gy) else null,last)
        repeat(16) {
            if(minOf(tx,ty)>length) return Targets(build=last)
            if(tx.isFinite() && ty.isFinite() && abs(tx-ty)<=1e-10) {
                val across=tile(cx+sx,cy)
                if(across!=Tile.AIR) return hit(cx+sx,cy,across)
                val above=tile(cx,cy+sy)
                if(above!=Tile.AIR) return hit(cx,cy+sy,above)
                cx+=sx; cy+=sy; tx+=deltaX; ty+=deltaY
            } else if(tx<ty) { cx+=sx; tx+=deltaX }
            else { cy+=sy; ty+=deltaY }
            val m=tile(cx,cy)
            if(m!=Tile.AIR) return hit(cx,cy,m)
            if(within(cx,cy)) last=Cell(cx,cy)
        }
        return Targets(build=last)
    }
}
