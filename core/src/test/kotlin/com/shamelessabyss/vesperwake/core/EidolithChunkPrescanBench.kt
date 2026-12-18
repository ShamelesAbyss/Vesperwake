// SPDX-License-Identifier: Apache-2.0

package com.shamelessabyss.vesperwake.core
fun main() {
    val width=96; val rows=64; val left=-43; val top=-12
    val firstX=Math.floorDiv(left,8); val lastX=Math.floorDiv(left+width-1,8)
    val firstY=Math.floorDiv(top,8); val lastY=Math.floorDiv(top+rows-1,8)
    val scratch=IntArray(64)
    val rng=java.util.Random(4294)
    val rasters=Array(8) { sample -> IntArray(width*rows) { pos ->
        val y=pos/width; val x=pos%width
        if((y<22 && sample%2==0) || (x in 33..45 && y in 38..53) || rng.nextInt(5)==0) 0 else 1+rng.nextInt(5)
    } }
    val masks=rasters.map { r->PrismaVisibilityMask(BooleanArray(r.size) { it%7==0 }) }
    fun time(old:Boolean,loops:Int):Pair<Long,Int> {
        var count=0
        val start=System.nanoTime()
        repeat(loops) {
            for(i in rasters.indices) for(y in firstY..lastY) for(x in firstX..lastX) {
                val has=if(old) {
                    PrismaAtlas.chunkDescriptor(rasters[i],width,rows,left,top,x,y,scratch,masks[i])
                    scratch.any { it>=0 }
                } else PrismaAtlas.chunkHasTerrain(rasters[i],width,rows,left,top,x,y)
                if(has) count++
            }
        }
        return System.nanoTime()-start to count
    }
    repeat(3) { check(time(true,60).second==time(false,60).second) }
    val a=LongArray(7); val b=LongArray(7)
    val loops=100
    for(i in a.indices) {
        val m=if(i%2==0) time(true,loops) to time(false,loops) else time(false,loops).let { fast->time(true,loops) to fast }
        check(m.first.second==m.second.second)
        a[i]=m.first.first; b[i]=m.second.first
    }
    a.sort(); b.sort()
    val windows=loops*rasters.size
    println("HOST_CHUNK_PRESCAN_BENCH: ${a[3]/windows}ns→${b[3]/windows}ns per 96x64 viewport; 7 paired repetitions x 800, eight fixed synthetic rasters")
}
