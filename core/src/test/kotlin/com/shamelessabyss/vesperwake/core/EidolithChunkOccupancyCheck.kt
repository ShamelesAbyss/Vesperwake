// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    val random=java.util.Random(0x4549444f)
    val exact=IntArray(PrismaAtlas.CHUNK_TILES*PrismaAtlas.CHUNK_TILES)
    var compared=0
    repeat(300) { case ->
        val cols=1+random.nextInt(128)
        val rows=1+random.nextInt(128)
        val left=when(case%7) {0->Int.MIN_VALUE;1->Int.MAX_VALUE-cols+1;else->random.nextInt(401)-200}
        val top=when(case%5) {0->Int.MIN_VALUE;1->Int.MAX_VALUE-rows+1;else->random.nextInt(401)-200}
        val cells=IntArray(cols*rows) { if(case%6==0 || random.nextInt(5)!=0) 0 else 1+random.nextInt(5) }
        val visibility=PrismaVisibilityMask(BooleanArray(cells.size) { random.nextBoolean() })
        val firstX=Math.floorDiv(left,PrismaAtlas.CHUNK_TILES)
        val firstY=Math.floorDiv(top,PrismaAtlas.CHUNK_TILES)
        val lastX=Math.floorDiv((left.toLong()+cols-1).toInt(),PrismaAtlas.CHUNK_TILES)
        val lastY=Math.floorDiv((top.toLong()+rows-1).toInt(),PrismaAtlas.CHUNK_TILES)
        for(y in firstY-1..lastY+1) for(x in firstX-1..lastX+1) {
            PrismaAtlas.chunkDescriptor(cells,cols,rows,left,top,x,y,exact,visibility)
            check(PrismaAtlas.chunkHasTerrain(cells,cols,rows,left,top,x,y)==exact.any { it>=0 })
            compared++
        }
    }
    check(!PrismaAtlas.chunkHasTerrain(intArrayOf(Tile.LUMEN.ordinal),1,1,0,0,Int.MAX_VALUE,Int.MIN_VALUE))
    println("EIDOLITH_CHUNK_OCCUPANCY_PASS: ${compared} exact descriptor comparisons, including empty, lit and clipped rasters")
}
