// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.random.Random

fun main() {
    val cols=32
    val rows=16
    val cells=IntArray(cols*rows){Tile.STONE.ordinal}
    val ore=ByteArray(cells.size)
    val full=PrismaVisibilityMask(BooleanArray(cells.size){true})
    val expected=IntArray(64)
    val got=IntArray(64)
    val cache=PrismaChunkDescriptorCache(2)
    fun chunk(x:Int,y:Int=0,light:PrismaVisibilityMask=full) {
        cache.write(cells,cols,rows,0,0,x,y,got,light)
        PrismaAtlas.chunkDescriptor(cells,cols,rows,0,0,x,y,expected,light)
        check(got.contentEquals(expected))
    }
    chunk(0); chunk(1); chunk(0); chunk(2)
    check(cache.fullBuilds==3L)
    chunk(0); check(cache.fullBuilds==3L)
    chunk(1); check(cache.fullBuilds==4L)
    // A warm signature must not alias an invalid tile through low-byte truncation.
    chunk(0)
    cells[0]=Tile.STONE.ordinal+256
    check(runCatching{cache.write(cells,cols,rows,0,0,0,0,got,full)}.exceptionOrNull() is IllegalArgumentException)
    cells[0]=Tile.STONE.ordinal
    val warm=EidolithCanonicalWsiPacket()
    val rng=Random(151)
    repeat(512){round->
        val edge=when(round%4){0->7;1->8;2->15;else->16}
        val n=rng.nextInt(rows)*cols+edge
        cells[n]=rng.nextInt(6)
        ore[n]=if(round%2==0)OreVisibility.HIDDEN else 0
        val mask=PrismaVisibilityMask(BooleanArray(cells.size){ (it+round/4)%5!=0 })
        chunk(0,0,mask);chunk(1,0,mask);chunk(2,1,mask)
        val shift=round%8
        val a=checkNotNull(warm.build(0,0,cols,rows,cells,ore,mask,192,128,-shift,0,8))
        val b=checkNotNull(EidolithCanonicalWsiPacket().build(0,0,cols,rows,cells,ore,mask,192,128,-shift,0,8))
        check(a.contentEquals(b))
    }
    println("EIDOLITH_CHUNK_DESCRIPTOR_CACHE_PASS: LRU, invalid alias, 1536 descriptor and 512 packet comparisons")
}
