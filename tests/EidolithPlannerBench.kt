// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.lang.management.ManagementFactory

/** Optional host-only probe. Measures the complete planner, excluding raster creation. */
object EidolithPlannerBench {
    @JvmStatic fun main(args:Array<String>) {
        val meter=ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        check(meter.isThreadAllocatedMemorySupported)
        meter.isThreadAllocatedMemoryEnabled=true
        @Suppress("DEPRECATION")
        val thread=Thread.currentThread().id
        val raster=EidolithChunkDelta.Bounds(-65,-65,128,128)
        val views=List(16) { EidolithChunkDelta.Bounds(-64+it,-48,108,80) }
        val world=Any()
        val cells=IntArray(128*128) { Tile.STONE.ordinal }
        val ore=ByteArray(cells.size)
        val light=PrismaVisibilityMask(BooleanArray(cells.size))
        val empty=EidolithChunkDelta.Known(world,emptyMap())
        for(pan in listOf(false,true)) {
            val planner=EidolithChunkDelta(EidolithChunkDelta.UploadScope.VISIBLE_ONLY,8)
            val times=mutableListOf<Long>()
            val sizes=mutableListOf<Long>()
            var checksum=0L
            repeat(11) { sample ->
                val allocated=meter.getThreadAllocatedBytes(thread)
                val start=System.nanoTime()
                repeat(500) { i ->
                    val view=views[if(pan) i%views.size else 0]
                    cells[64*128+64]=if(i%2==0) Tile.AIR.ordinal else Tile.STONE.ordinal
                    val result=planner.plan(world,raster,view,cells,ore,light,empty,empty,4)
                    for(upload in result.uploads) {
                        checksum=31*checksum+upload.chunk.hashCode()
                        checksum=31*checksum+upload.descriptor.contentHashCode()
                    }
                }
                val elapsed=System.nanoTime()-start
                val bytes=meter.getThreadAllocatedBytes(thread)-allocated
                if(sample>=4) {
                    times.add(elapsed/500)
                    sizes.add(bytes/500)
                }
            }
            println("pan=$pan ns/plan="+times.sorted()[3]+" bytes/plan="+sizes.sorted()[3]+" checksum=$checksum")
        }
    }
}
