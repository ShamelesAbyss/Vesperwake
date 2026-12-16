package com.shamelessabyss.vesperwake.core

/** Developer-preview cache. Single-thread owned, no disk, prefetch or background jobs. */
class LivingChunkAccess(private val plan:LivingWorldPlan,
                        val capacity:Int=LivingWorldDescriptor.PREVIEW_CACHE_CHUNKS) {
    init { require(capacity in 1..LivingWorldDescriptor.PREVIEW_CACHE_CHUNKS) }
    private val access=LinkedHashMap<Long,LivingWorldPlan.Chunk>(capacity,0.75f,true)
    private var hits=0L
    private var misses=0L
    private var evictions=0L
    data class Stats(val hits:Long,val misses:Long,val evictions:Long,val residentChunks:Int)
    fun stats()=Stats(hits,misses,evictions,access.size)
    fun chunk(cx:Int,cy:Int):LivingWorldPlan.Chunk {
        require(plan.descriptor.size.containsChunk(cx,cy)) { "Chunk is outside the selected footprint" }
        val key=(cx.toLong() shl 32) or (cy.toLong() and 0xffff_ffffL)
        access[key]?.let { hit -> hits=increment(hits); return hit }
        val loaded=plan.chunk(cx,cy)
        misses=increment(misses)
        if(access.size==capacity) {
            val oldest=access.entries.iterator(); oldest.next(); oldest.remove()
            evictions=increment(evictions)
        }
        access[key]=loaded
        return loaded
    }
    fun tile(x:Int,y:Int):LivingWorldPlan.Cell {
        val edge=RegionBlueprint.CHUNK_COLUMNS
        return chunk(Math.floorDiv(x,edge),Math.floorDiv(y,edge))[
            Math.floorMod(x,edge),Math.floorMod(y,edge)]
    }
    private fun increment(n:Long)=if(n==Long.MAX_VALUE)n else n+1L
}
