package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

enum class MothBehavior { ORBIT, SHELTER }
data class MirrorMoth(val lanternX:Int,val lanternY:Int,val x:Double,val y:Double,val behavior:MothBehavior)

object MirrorMoths {
    const val MAX_VISIBLE=3
    private val dx=intArrayOf(-1,0,1,1,1,0,-1,-1)
    private val dy=intArrayOf(-1,-1,-1,0,1,1,1,0)
    private data class Lantern(val x:Int,val y:Int,val squared:Int)
    fun nearby(w:Sandbox):List<MirrorMoth> = sample(w.seed,w.clockTicks,w.dayPhase,
        floor(w.x).toInt(),floor(w.y).toInt(),w::weatherAt,w::isPlacedLumen,w::tile)

    internal fun sample(seed:Long,tick:Long,phase:Double,px:Int,py:Int,weather:(Int)->Weather,
        isLantern:(Int,Int)->Boolean,tile:(Int,Int)->Tile):List<MirrorMoth> {
        if(tick<0 || phase !in .44.. .66 || px !in -1_000_000..1_000_000 || py !in -96..127) return emptyList()
        val candidates=ArrayList<Lantern>(MAX_VISIBLE)
        for(y in py-6..py+6) for(x in px-8..px+8) {
            if(!isLantern(x,y) || tile(x,y)!=Tile.LUMEN) continue
            val xx=x-px; val yy=y-py; val d=xx*xx+yy*yy
            val at=candidates.indexOfFirst{it.squared>d}
            if(at<0 && candidates.size==MAX_VISIBLE) continue
            candidates.add(if(at<0)candidates.size else at,Lantern(x,y,d))
            if(candidates.size>MAX_VISIBLE) candidates.removeAt(MAX_VISIBLE)
        }
        if(candidates.isEmpty()) return emptyList()
        val visible=ArrayList<MirrorMoth>(MAX_VISIBLE)
        for(l in candidates) {
            var air=0
            for(i in 0..7) if(tile(l.x+dx[i],l.y+dy[i])==Tile.AIR) air=air or (1 shl i)
            fun open(i:Int) = air and (1 shl (i and 7)) != 0
            if(weather(l.x)==Weather.RAIN) {
                val perch=(0..7).firstOrNull{i -> open(i) && (1..3).any{j -> tile(l.x+dx[i],l.y+dy[i]-j)!=Tile.AIR}}
                if(perch!=null) visible.add(MirrorMoth(l.x,l.y,l.x+dx[perch]+.5,l.y+dy[perch]+.5,MothBehavior.SHELTER))
                continue
            }
            var start=0; var size=if(air==255)8 else 0
            for(i in 0..7) {
                if(!open(i) || open(i-1)) continue
                var n=1; while(n<8 && open(i+n)) n++
                if(n>size) { start=i; size=n }
            }
            if(size<2) continue
            val mixed=seed xor (l.x.toLong()*-7046029254386353131L) xor (l.y.toLong()*-4658895280553007687L)
            val fullRing=size==8
            val period=if(fullRing)120L else (size-1)*30L
            val elapsed=(tick%period+Math.floorMod(mixed,period))%period
            val motion=if(fullRing || elapsed<period/2) elapsed else period-elapsed
            val first=(motion/15L).toInt(); val p=(start+first) and 7
            val q=if(fullRing) (p+1) and 7 else (start+minOf(first+1,size-1)) and 7
            val frac=(motion%15L)/15.0
            visible.add(MirrorMoth(l.x,l.y,l.x+.5+dx[p]+(dx[q]-dx[p])*frac,l.y+.5+dy[p]+(dy[q]-dy[p])*frac,MothBehavior.ORBIT))
        }
        return visible
    }
}
