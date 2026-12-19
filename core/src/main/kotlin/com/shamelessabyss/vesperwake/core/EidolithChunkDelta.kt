// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * One worker-owned, pure viewport delta. It owns no native resources, paints
 * nothing, and never queries Sandbox. Invalidations always precede uploads.
 * Exact canonical chunk descriptors, not a terrain epoch or hash, decide reuse.
 */
class EidolithChunkDelta {
    companion object {
        const val MAX_UPLOADS_PER_PLAN=4
        private const val MAX_VIEWPORT_CHUNKS=17*17
        private const val N=PrismaAtlas.CHUNK_TILES
    }

    data class Chunk(val x:Int,val y:Int)
    data class Bounds(val left:Int,val top:Int,val cols:Int,val rows:Int) {
        init {
            require(cols in 1..128 && rows in 1..128)
            require(right<=Int.MAX_VALUE.toLong()+1 && bottom<=Int.MAX_VALUE.toLong()+1)
        }
        internal val firstX get()=Math.floorDiv(left,N)
        internal val firstY get()=Math.floorDiv(top,N)
        internal val lastX get()=Math.floorDiv((right-1).toInt(),N)
        internal val lastY get()=Math.floorDiv((bottom-1).toInt(),N)
        internal val right get()=left.toLong()+cols
        internal val bottom get()=top.toLong()+rows
    }
    /** Arrays are read-only and borrowed on the planner's owner thread during [plan]. */
    data class Known(val world:Any,val descriptors:Map<Chunk,IntArray>)
    /** A distinct copy owned by the consumer for the lifetime of this request. */
    data class Upload(val chunk:Chunk,val descriptor:IntArray)
    data class Plan(val retireResidents:List<Chunk>,val discardPending:List<Chunk>,val uploads:List<Upload>)
    private data class Ranked(val chunk:Chunk,val visibleArea:Int,val centerDistance:Long):Comparable<Ranked> {
        // Primitive comparisons avoid boxing keys for every comparison during a pan.
        override fun compareTo(other:Ranked):Int {
            if((visibleArea==0)!=(other.visibleArea==0)) return if(visibleArea==0) 1 else -1
            if(centerDistance!=other.centerDistance) return centerDistance.compareTo(other.centerDistance)
            if(visibleArea!=other.visibleArea) return other.visibleArea.compareTo(visibleArea)
            if(chunk.y!=other.chunk.y) return chunk.y.compareTo(other.chunk.y)
            return chunk.x.compareTo(other.chunk.x)
        }
    }

    // One geometry per worker. Never cache a world, a descriptor or a selection:
    // an edit or light change can change the eligible set at an unchanged camera.
    private class Ranking(val raster:Bounds,val view:Bounds,val order:List<Ranked>)
    private var previous:Ranking?=null

    private fun rankedChunks(raster:Bounds,onScreen:Bounds):List<Ranked> {
        val old=previous
        if(old!=null && old.raster==raster && old.view==onScreen) return old.order
        val order=ArrayList<Ranked>((raster.lastX-raster.firstX+1)*(raster.lastY-raster.firstY+1))
        val centerX=onScreen.left.toLong()+onScreen.right
        val centerY=onScreen.top.toLong()+onScreen.bottom
        for(y in raster.firstY..raster.lastY) for(x in raster.firstX..raster.lastX) {
            val l=x.toLong()*N; val t=y.toLong()*N
            val iw=(minOf(l+N,onScreen.right)-maxOf(l,onScreen.left.toLong())).coerceAtLeast(0)
            val ih=(minOf(t+N,onScreen.bottom)-maxOf(t,onScreen.top.toLong())).coerceAtLeast(0)
            val d=kotlin.math.abs(l*2+N-centerX)+kotlin.math.abs(t*2+N-centerY)
            order.add(Ranked(Chunk(x,y),(iw*ih).toInt(),d))
        }
        order.sort()
        previous=Ranking(raster,onScreen,order)
        return order
    }

    private val canvasCamouflage=PrismaTerrainBuffer()
    private val scratch=IntArray(N*N)

    fun plan(world:Any,raster:Bounds,onScreen:Bounds,cells:IntArray,ore:ByteArray,visibility:PrismaVisibilityMask,
             resident:Known,pending:Known,budget:Int):Plan {
        require(budget in 0..MAX_UPLOADS_PER_PLAN)
        require(onScreen.left>=raster.left && onScreen.top>=raster.top &&
            onScreen.right<=raster.right && onScreen.bottom<=raster.bottom)
        require(cells.size==raster.cols*raster.rows && ore.size==cells.size && visibility.size==cells.size)
        require(resident.descriptors.size<=MAX_VIEWPORT_CHUNKS && pending.descriptors.size<=MAX_UPLOADS_PER_PLAN)
        val masked=canvasCamouflage.prepare(cells,ore)
        val retire=ArrayList<Chunk>()
        val discard=ArrayList<Chunk>()
        val uploads=ArrayList<Upload>(budget)
        val matchingResident=if(resident.world===world) resident.descriptors else emptyMap<Chunk,IntArray>().also { retire.addAll(resident.descriptors.keys) }
        val matchingPending=if(pending.world===world) pending.descriptors else emptyMap<Chunk,IntArray>().also { discard.addAll(pending.descriptors.keys) }
        val order=rankedChunks(raster,onScreen)
        for((key) in order) {
            PrismaAtlas.chunkDescriptor(masked,raster.cols,raster.rows,raster.left,raster.top,key.x,key.y,scratch,visibility)
            val present=scratch.any { it>=0 }
            val cached=matchingResident[key]
            val waiting=matchingPending[key]
            val residentMatch=present && cached!=null && cached.contentEquals(scratch)
            val pendingMatch=present && waiting!=null && waiting.contentEquals(scratch)
            if(cached!=null && !residentMatch) retire.add(key)
            if(waiting!=null && (!pendingMatch || residentMatch)) discard.add(key)
            if(present && !residentMatch && !pendingMatch && uploads.size<budget)
                uploads.add(Upload(key,scratch.copyOf()))
        }
        // Do not allow old queued guard/off-screen work to crowd out a new viewport.
        for(key in matchingPending.keys)
            if(key.x !in raster.firstX..raster.lastX || key.y !in raster.firstY..raster.lastY) discard.add(key)
        return Plan(retire,discard,uploads)
    }
}
