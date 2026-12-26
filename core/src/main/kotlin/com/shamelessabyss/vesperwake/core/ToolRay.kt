package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

object ToolRay {
    const val MIN_RANGE=1.5
    const val MAX_RANGE=4.4
    data class Cell(val x:Int,val y:Int)
    data class Targets(val mine:Cell?=null,val build:Cell?=null)
    /** A direct tap behind a solid never falls through to a nearer cell.
     * Run the same corner rules for the preview and the eventual worker command. */
    fun exact(x:Double,y:Double,point:WorldPoint,mine:Boolean,tile:(Int,Int)->Tile):Cell? {
        if(!point.x.isFinite() || !point.y.isFinite())return null
        val gx=point.column
        val gy=point.row
        val dx=gx+.5-x; val dy=gy+.5-y
        val length=hypot(dx,dy)
        if(!length.isFinite() || length>5.0 || length<1e-6)return null
        val hit=trace(x,y,dx,dy,1.0,tile,length)
        val candidate=if(mine)hit.mine else hit.build
        return candidate?.takeIf { it.x==gx && it.y==gy }
    }

    enum class MiningPath { FREE, SINGLE, WALK }

    /** Direction history only. Enter through the original narrow cone.
     * Keep that lane through a small thumb tremor until a deliberate turn.
     * Reversing direction, re-gripping or returning to neutral starts fresh. */
    enum class PickLane {
        NONE, UP, DOWN, LEFT, RIGHT, WALK_LEFT, WALK_RIGHT;

        fun follow(dx:Double,dy:Double):PickLane {
            val x=abs(dx);val y=abs(dy)
            if(!x.isFinite() || !y.isFinite() || maxOf(x,y)<=1e-12)return NONE
            val shaft=if(dy<0)UP else DOWN
            if(x<=y*(if(this==shaft).16 else .125))return shaft
            val row=if(dx<0)LEFT else RIGHT
            if(y<=x*(if(this==row).16 else .125))return row
            val walk=if(dx<0)WALK_LEFT else WALK_RIGHT
            if(y<=x*(if(this==row || this==walk).24 else .20))return walk
            return NONE
        }
    }

    fun smartMine(x:Double,y:Double,ax:Double,ay:Double,strength:Double,path:MiningPath,
                  tile:(Int,Int)->Tile):Cell? = smartMine(x,y,ax,ay,strength,path,PickLane.NONE,tile)

    /** The intent carries a lane, never a hit. Revalidate every ray against
     * the current geometry and actual reach on both preview and worker.
     * Snapping a pick must not move a grapple, weapon or placement ray. */
    fun smartMine(x:Double,y:Double,ax:Double,ay:Double,strength:Double,path:MiningPath,
                  lane:PickLane,tile:(Int,Int)->Tile):Cell? {
        if(path!=MiningPath.FREE)when(lane.follow(ax,ay)){
            PickLane.UP,PickLane.DOWN -> return trace(x,y,0.0,ay,strength,tile).mine
            PickLane.LEFT,PickLane.RIGHT -> return if(path==MiningPath.WALK)
                passage(x,y,ax,0.0,strength,tile) else trace(x,y,ax,0.0,strength,tile).mine
            PickLane.WALK_LEFT,PickLane.WALK_RIGHT -> if(path==MiningPath.WALK)
                return passage(x,y,ax,0.0,strength,tile)
            PickLane.NONE -> Unit
        }
        return trace(x,y,ax,ay,strength,tile).mine
    }

    /** A walking tunnel clears the nearest body-height face, top first.
     * Crossing the horizontal axis by a pixel must not reset mining work. */
    fun passage(x:Double,y:Double,ax:Double,ay:Double,strength:Double,tile:(Int,Int)->Tile):Cell? {
        if(!x.isFinite() || !y.isFinite() || abs(x)>1_000_000.0 || abs(y)>1_000_000.0 ||
            !ax.isFinite() || !ay.isFinite() || !strength.isFinite())return null
        if(abs(ax)<=1e-12 || abs(ay)>abs(ax)*.20)return trace(x,y,ax,ay,strength,tile).mine
        val sign=if(ax<0)-1 else 1
        val base=floor(x).toInt()
        // Match VesperWorld.blocked, including its exclusive floor edge.
        val top=floor(y-.72).toInt();val bottom=floor(y+.719999).toInt()
        val limit=MIN_RANGE+(MAX_RANGE-MIN_RANGE)*strength.coerceIn(0.0,1.0)
        for(i in 1..5){
            val tx=base+sign*i
            if(abs(tx+.5-x)>limit+.5)break
            var blocked=false
            for(ty in top..bottom) {
                val material=tile(tx,ty)
                if(material==Tile.AIR)continue
                blocked=true
                if(material==Tile.BEDROCK)continue
                // Centre the bearing on this row, but never borrow extra
                // distance from a direct world tap at the edge of reach.
                val hit=trace(x,y,tx+.5-x,ty+.5-y,strength,tile).mine
                if(hit!=null && hit.x==tx && hit.y==ty)return hit
            }
            if(blocked)break
        }
        return null
    }

    /** Ordered grid crossings. At a corner, side obstacles block before the diagonal cell. */
    fun trace(x:Double,y:Double,aimX:Double,aimY:Double,strength:Double,tile:(Int,Int)->Tile):Targets =
        trace(x,y,aimX,aimY,strength,tile,null)

    private fun trace(x:Double,y:Double,aimX:Double,aimY:Double,strength:Double,
        tile:(Int,Int)->Tile,distance:Double?):Targets {
        if(!x.isFinite() || !y.isFinite() || abs(x)>1_000_000.0 || abs(y)>1_000_000.0 ||
            !aimX.isFinite() || !aimY.isFinite() || !strength.isFinite()) return Targets()
        val maximum=maxOf(abs(aimX),abs(aimY))
        if(maximum<=1e-12) return Targets()
        val rx=aimX/maximum; val ry=aimY/maximum; val norm=hypot(rx,ry)
        val dx=rx/norm; val dy=ry/norm
        val length=distance ?: (MIN_RANGE+(MAX_RANGE-MIN_RANGE)*strength.coerceIn(0.0,1.0))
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
