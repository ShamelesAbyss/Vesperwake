package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Geometry survey, not a claim about physical traversal or gameplay. */
object RegionAnchors {
    data class Cell(val x:Int,val y:Int)
    data class Survey(val spawn:Cell,val hasTerrainLee:Boolean,
                      val airConnectedLumen:Cell?,val mappedLumen:Cell?)
    private val dx=intArrayOf(1,-1,0,0)
    private val dy=intArrayOf(0,0,-1,1)
    private val air=RegionBlueprint.Stratum.AIR
    private val lumen=RegionBlueprint.Stratum.LUMEN_POCKET

    fun choose(world:RegionBlueprint,nearX:Int):Survey =
        sample(nearX,{world.column(it).surfaceY},world::stratum)

    internal fun sample(nearX:Int,surface:(Int)->Int,tile:(Int,Int)->RegionBlueprint.Stratum):Survey {
        val lo=RegionBlueprint.MIN_X; val hi=RegionBlueprint.MAX_X
        require(nearX in lo..hi)
        fun get(x:Int,y:Int)=if(x in lo..hi && y in RegionBlueprint.MIN_Y..RegionBlueprint.MAX_Y) tile(x,y)
            else RegionBlueprint.Stratum.BEDROCK
        fun lee(x:Int,y:Int):Boolean {
            if(x<lo+4 || x>hi-4) return false
            return (2..4).any{surface(x-it)<=y-2} && (2..4).any{surface(x+it)<=y-2}
        }
        var spawn:Cell?=null
        var hasLee=false
        var distance=Int.MAX_VALUE
        for(x in maxOf(lo,nearX-12)..minOf(hi,nearX+12)) {
            val floor=surface(x)
            if(floor !in RegionBlueprint.MIN_Y+2..RegionBlueprint.MAX_Y ||
                get(x,floor)!=RegionBlueprint.Stratum.SILT || get(x,floor-1)!=air || get(x,floor-2)!=air) continue
            val sheltered=lee(x,floor); val d=abs(x-nearX)
            if(spawn==null || (sheltered && !hasLee) || (sheltered==hasLee && d<distance)) {
                spawn=Cell(x,floor-1); hasLee=sheltered; distance=d
            }
        }
        val start=requireNotNull(spawn) { "No valid surface anchor" }
        val left=maxOf(lo,start.x-24); val right=minOf(hi,start.x+24)
        val top=maxOf(RegionBlueprint.MIN_Y,start.y-8); val bottom=minOf(RegionBlueprint.MAX_Y,start.y+30)
        val width=right-left+1
        val scan=Array(width*(bottom-top+1)){i->get(left+i%width,top+i/width)}
        fun id(x:Int,y:Int)=(y-top)*width+x-left
        fun inside(x:Int,y:Int)=x in left..right && y in top..bottom
        var mapped:Cell?=null; var nearest=Int.MAX_VALUE
        for(i in scan.indices) if(scan[i]==lumen) {
            val x=left+i%width; val y=top+i/width; val d=abs(x-start.x)+abs(y-start.y)
            if(d<nearest){ nearest=d; mapped=Cell(x,y) }
        }
        // Two vertical air cells per BFS node. Movement, fall safety and return are separate.
        val visited=BooleanArray(scan.size)
        val queue=IntArray(scan.size)
        var read=0; var write=0
        fun offer(x:Int,y:Int) {
            if(!inside(x,y) || y<=top) return
            val n=id(x,y)
            if(!visited[n] && scan[n]==air && scan[n-width]==air) {
                visited[n]=true
                queue[write++]=n
            }
        }
        offer(start.x,start.y)
        while(read<write) {
            val i=queue[read++]; val x=left+i%width; val y=top+i/width
            for(k in dx.indices) {
                val nx=x+dx[k]; val ny=y+dy[k]
                if(!inside(nx,ny)) continue
                if(scan[id(nx,ny)]==lumen) return Survey(start,hasLee,Cell(nx,ny),mapped)
                offer(nx,ny)
            }
        }
        return Survey(start,hasLee,null,mapped)
    }
}
