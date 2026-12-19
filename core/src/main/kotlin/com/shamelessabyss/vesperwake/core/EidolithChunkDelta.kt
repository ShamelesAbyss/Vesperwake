// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * One worker-owned, pure viewport delta. It owns no native resources, paints
 * nothing, and never queries Sandbox. Invalidations always precede uploads.
 * Exact canonical chunk descriptors, not a terrain epoch or hash, decide reuse.
 */
class EidolithChunkDelta(private val visibleTargetCapacity:Int?=null) {
    companion object {
        const val MAX_UPLOADS_PER_PLAN=4
        private const val MAX_VIEWPORT_CHUNKS=17*17
        private const val N=PrismaAtlas.CHUNK_TILES
    }

    init { require(visibleTargetCapacity==null || visibleTargetCapacity in 1..MAX_VIEWPORT_CHUNKS) }

    data class Chunk(val x:Int,val y:Int)
    data class Bounds(val left:Int,val top:Int,val cols:Int,val rows:Int) {
        init {
            require(cols in 1..128 && rows in 1..128)
            require(right<=Int.MAX_VALUE.toLong()+1 && bottom<=Int.MAX_VALUE.toLong()+1)
        }
        internal val right get()=left.toLong()+cols
        internal val bottom get()=top.toLong()+rows
    }
    /** Arrays are read-only and borrowed on the planner's owner thread during [plan]. */
    data class Known(val world:Any,val descriptors:Map<Chunk,IntArray>)
    /** A distinct copy owned by the consumer for the lifetime of this request. */
    data class Upload(val chunk:Chunk,val descriptor:IntArray)
    data class Plan(val retireResidents:List<Chunk>,val discardPending:List<Chunk>,val uploads:List<Upload>)
    private data class Ranked(val chunk:Chunk,val visibleArea:Int,val centerDistance:Long)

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
        val firstX=Math.floorDiv(raster.left,N)
        val firstY=Math.floorDiv(raster.top,N)
        val lastX=Math.floorDiv((raster.right-1).toInt(),N)
        val lastY=Math.floorDiv((raster.bottom-1).toInt(),N)
        val order=ArrayList<Ranked>((lastX-firstX+1)*(lastY-firstY+1))
        val centerX=onScreen.left.toLong()+onScreen.right
        val centerY=onScreen.top.toLong()+onScreen.bottom
        for(y in firstY..lastY) for(x in firstX..lastX) {
            val l=x.toLong()*N; val t=y.toLong()*N
            val iw=(minOf(l+N,onScreen.right)-maxOf(l,onScreen.left.toLong())).coerceAtLeast(0)
            val ih=(minOf(t+N,onScreen.bottom)-maxOf(t,onScreen.top.toLong())).coerceAtLeast(0)
            val d=kotlin.math.abs(l*2+N-centerX)+kotlin.math.abs(t*2+N-centerY)
            order.add(Ranked(Chunk(x,y),(iw*ih).toInt(),d))
        }
        order.sortWith(compareBy<Ranked>({ it.visibleArea==0 },{ it.centerDistance },{ -it.visibleArea },
            { it.chunk.y },{ it.chunk.x }))
        // The Fold preview's immutable uploads cannot be reclaimed safely. Select
        // only a bounded working set of chunks with actual onscreen material.
        // The ordinary fixture keeps its historical guard-prefetch behavior.
        val selected=visibleTargetCapacity?.let { limit ->
            val keep=LinkedHashMap<Chunk,IntArray>(limit)
            val queued=LinkedHashMap<Chunk,IntArray>(minOf(limit,MAX_UPLOADS_PER_PLAN))
            val newcomers=LinkedHashMap<Chunk,IntArray>(minOf(limit,budget))
            // Camera jitter must not evict an already exact onscreen terrain image
            // merely to improve its rank. Respect in-flight work before spending.
            for((key,area) in order) {
                if(area==0 || keep.size==limit) break
                PrismaAtlas.chunkDescriptor(masked,raster.cols,raster.rows,raster.left,raster.top,key.x,key.y,scratch,visibility)
                if(!hasVisibleMaterial(key,onScreen)) continue
                val cached=matchingResident[key]
                val waiting=matchingPending[key]
                when {
                    cached!=null && cached.contentEquals(scratch) -> keep[key]=cached
                    waiting!=null && waiting.contentEquals(scratch) -> queued[key]=waiting
                    newcomers.size<minOf(limit,budget) -> newcomers[key]=scratch.copyOf()
                }
            }
            for((key,descriptor) in queued) {
                if(keep.size==limit) break
                keep[key]=descriptor
            }
            for((key,descriptor) in newcomers) {
                if(keep.size==limit) break
                keep[key]=descriptor
            }
            for(key in matchingResident.keys) if(key !in keep) retire.add(key)
            for(key in matchingPending.keys) if(key !in keep) discard.add(key)
            keep
        }
        if(selected!=null) {
            for((key,descriptor) in selected) {
                val cached=matchingResident[key]
                val waiting=matchingPending[key]
                val residentMatch=cached!=null && cached.contentEquals(descriptor)
                val pendingMatch=waiting!=null && waiting.contentEquals(descriptor)
                if(cached!=null && !residentMatch) retire.add(key)
                if(waiting!=null && (!pendingMatch || residentMatch)) discard.add(key)
                if(!residentMatch && !pendingMatch && uploads.size<budget)
                    uploads.add(Upload(key,descriptor))
            }
            return Plan(retire,discard,uploads)
        }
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
            if(key.x !in firstX..lastX || key.y !in firstY..lastY) discard.add(key)
        return Plan(retire,discard,uploads)
    }

    private fun hasVisibleMaterial(chunk:Chunk,screen:Bounds):Boolean {
        val left=chunk.x.toLong()*N
        val top=chunk.y.toLong()*N
        val fromX=(maxOf(left,screen.left.toLong())-left).toInt()
        val untilX=(minOf(left+N,screen.right)-left).toInt()
        val fromY=(maxOf(top,screen.top.toLong())-top).toInt()
        val untilY=(minOf(top+N,screen.bottom)-top).toInt()
        for(y in fromY until untilY) for(x in fromX until untilX)
            if(scratch[y*N+x]>=0) return true
        return false
    }
}
