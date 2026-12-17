package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Bounded geometric evidence only: do not equate it with live platformer physics. */
object TrailAccessWitness {
    enum class Profile(val rise:Int,val drop:Int) { LEVEL_ONLY(0,0), SHORT_STEP(1,3) }
    enum class Verdict { INVALID_START, INVALID_TARGET, NO_OUTBOUND, OUTBOUND_ONLY, GEOMETRIC_ROUND_TRIP }
    data class Cell(val x:Int,val y:Int)
    data class Box(val left:Int,val top:Int,val width:Int,val height:Int) {
        init {
            require(width in 3..41 && height in 3..33)
            require(left in RegionBlueprint.MIN_X..RegionBlueprint.MAX_X-width+1 &&
                top in RegionBlueprint.MIN_Y..RegionBlueprint.MAX_Y-height+1)
        }
    }
    data class Evidence(val verdict:Verdict,val outbound:List<Cell> = emptyList(),
                        val returnLeg:List<Cell> = emptyList())

    fun assess(box:Box,start:Cell,ore:Cell,profile:Profile,
               tile:(Int,Int)->RegionBlueprint.Stratum):Evidence {
        val w=box.width; val h=box.height; val n=w*h
        val air=RegionBlueprint.Stratum.AIR
        fun inside(x:Int,y:Int)=x in box.left until box.left+w && y in box.top until box.top+h
        if(!inside(start.x,start.y)) return Evidence(Verdict.INVALID_START)
        if(!inside(ore.x,ore.y)) return Evidence(Verdict.INVALID_TARGET)
        val sampled=Array(n){i->tile(box.left+i%w,box.top+i/w)}
        fun id(x:Int,y:Int)=(y-box.top)*w+x-box.left
        fun cell(i:Int)=Cell(box.left+i%w,box.top+i/w)
        fun pair(x:Int,y:Int)=inside(x,y) && y>box.top && sampled[id(x,y)]==air && sampled[id(x,y-1)]==air
        fun stand(x:Int,y:Int)=pair(x,y) && inside(x,y+1) && sampled[id(x,y+1)]!=air
        if(!stand(start.x,start.y)) return Evidence(Verdict.INVALID_START)
        if(sampled[id(ore.x,ore.y)]!=RegionBlueprint.Stratum.LUMEN_POCKET) return Evidence(Verdict.INVALID_TARGET)
        val home=id(start.x,start.y)
        fun edge(x:Int,y:Int,nx:Int,ny:Int):Boolean {
            if(!stand(nx,ny) || !stand(x,y) || abs(nx-x)!=1 || ny-y !in -profile.rise..profile.drop) return false
            if(ny<y) return (ny..y).all { pair(x,it) }
            return (y..ny).all { pair(nx,it) }
        }
        fun search(reverse:Boolean):Pair<IntArray,IntArray> {
            val parent=IntArray(n){-1}; val queue=IntArray(n)
            var at=0; var end=1; parent[home]=home; queue[0]=home
            val vertical=maxOf(profile.rise,profile.drop)
            while(at<end) {
                val prev=queue[at++]; val p=cell(prev)
                for(nx in p.x-1..p.x+1 step 2) for(ny in p.y-vertical..p.y+vertical) {
                    if(!inside(nx,ny)) continue
                    val j=id(nx,ny)
                    if(parent[j]>=0) continue
                    if(if(reverse) edge(nx,ny,p.x,p.y) else edge(p.x,p.y,nx,ny)) {
                        parent[j]=prev; queue[end++]=j
                    }
                }
            }
            return parent to queue.copyOf(end)
        }
        val (forward,reached)=search(false)
        val (back,_)=search(true)
        fun touches(p:Cell)=abs(p.x-ore.x)+abs(p.y-ore.y)==1 ||
            abs(p.x-ore.x)+abs(p.y-1-ore.y)==1
        val candidate=reached.firstOrNull{back[it]>=0 && touches(cell(it))}
            ?: reached.firstOrNull{touches(cell(it))} ?: return Evidence(Verdict.NO_OUTBOUND)
        fun trace(from:Int,parents:IntArray):List<Cell> {
            val result=ArrayList<Cell>()
            var i=from
            while(i!=home) { result.add(cell(i)); i=parents[i] }
            result.add(start)
            return result
        }
        val out=trace(candidate,forward).asReversed()
        return if(back[candidate]<0) Evidence(Verdict.OUTBOUND_ONLY,out)
        else Evidence(Verdict.GEOMETRIC_ROUND_TRIP,out,trace(candidate,back))
    }
}
