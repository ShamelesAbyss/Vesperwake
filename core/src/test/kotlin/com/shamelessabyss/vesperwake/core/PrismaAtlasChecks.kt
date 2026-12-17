package com.shamelessabyss.vesperwake.core

import kotlin.random.Random

/** Parent can call PrismaAtlasChecks.run() from the existing central check, unchanged here. */
object PrismaAtlasChecks {
    @JvmStatic fun main(args:Array<String>) { run() }
    fun run() {
        metadata()
        connectivity()
        invalidation()
        cacheBounds()
        println("PRISMA: 240 regions, 18 frames, 16 connections, buried ore masking, exact edit invalidation, byte/entry LRU bounds")
    }
    private fun metadata() {
        val occupied=HashSet<Pair<Int,Int>>()
        for(tile in 1..5) for(mask in 0..15) for(variant in 0..2) {
            val id=PrismaAtlas.terrainId(tile,mask,variant)
            val r=PrismaAtlas.terrain(id)
            check(id in 0 until 240 && r.asset==PrismaAtlas.TERRAIN_ASSET)
            check(r.width==24 && r.height==24 && r.left>=2 && r.top>=2)
            check(r.left+r.width+2<=PrismaAtlas.TERRAIN_WIDTH)
            check(r.top+r.height+2<=PrismaAtlas.TERRAIN_HEIGHT)
            check(occupied.add(r.left to r.top))
            check(r.left%28==2 && r.top%28==2)
        }
        check(occupied.size==240)
        val poseRanges=listOf(0..3,4..11,12..13,14..17)
        for((i,pose) in SurveyorPose.entries.withIndex()) {
            val reached=HashSet<Int>()
            for(tick in -200L..200L) {
                val frame=PrismaAtlas.animationFrame(pose,tick)
                check(frame in poseRanges[i]); reached.add(frame)
            }
            check(reached==poseRanges[i].toSet())
        }
        for(id in 0 until 18) {
            val r=PrismaAtlas.surveyor(id)
            check(r.asset==PrismaAtlas.SURVEYOR_ASSET && r.width==32 && r.height==48)
            check(r.anchorX==16 && r.anchorY==24)
            check(r.left+r.width+2<=PrismaAtlas.SURVEYOR_WIDTH)
            check(r.top+r.height+2<=PrismaAtlas.SURVEYOR_HEIGHT)
        }
        check(PrismaAtlas.variant(Int.MIN_VALUE,Int.MAX_VALUE,3) in 0..2)
        check(runCatching { PrismaAtlas.terrainId(0,15,0) }.isFailure)
        check(runCatching { PrismaAtlas.terrain(240) }.isFailure)
        check(runCatching { PrismaAtlas.surveyor(18) }.isFailure)
    }
    private fun connectivity() {
        val neighbors=intArrayOf(1,5,7,3)
        for(mask in 0..15) {
            val cells=IntArray(9); cells[4]=3
            for(n in 0..3) if(mask and (1 shl n)!=0) cells[neighbors[n]]=3
            check(PrismaAtlas.mask(cells,3,3,1,1)==mask)
        }
        check(PrismaAtlas.mask(intArrayOf(3),1,1,0,0)==15)
        check(PrismaAtlas.connects(1,2) && PrismaAtlas.connects(2,1))
        check(!PrismaAtlas.connects(3,2) && !PrismaAtlas.connects(0,0))
        // Enclosed ore and all surrounding seams must be identical to natural stone.
        val stone=IntArray(9) { 3 }; val buried=stone.copyOf().apply { this[4]=4 }
        check(!PrismaAtlas.hasAirNeighbor(buried,3,3,1,1))
        for(y in 0..2) for(x in 0..2) {
            check(PrismaAtlas.renderMaterial(buried,3,3,x,y)==3)
            check(PrismaAtlas.mask(stone,3,3,x,y)==PrismaAtlas.mask(buried,3,3,x,y))
        }
        check(PrismaAtlas.renderMaterial(intArrayOf(4),1,1,0,0)==3)
        buried[1]=0
        check(PrismaAtlas.hasAirNeighbor(buried,3,3,1,1))
        check(PrismaAtlas.renderMaterial(buried,3,3,1,1)==4)
        check(buried[4]==4) // no authoritative mutation
    }
    private fun invalidation() {
        val a=IntArray(64); val b=IntArray(64)
        fun desc(cells:IntArray,cols:Int,rows:Int,left:Int,top:Int,cx:Int,cy:Int,out:IntArray) =
            PrismaAtlas.chunkDescriptor(cells,cols,rows,left,top,cx,cy,out)
        val cells=IntArray(16*8) { 3 }
        desc(cells,16,8,0,0,0,0,a)
        desc(cells,16,8,0,0,0,0,b)
        check(a.contentEquals(b))
        // Edit lies in the adjacent chunk; last column's east bevel MUST invalidate.
        cells[4*16+8]=0
        desc(cells,16,8,0,0,0,0,b)
        check(!a.contentEquals(b))
        check(a.indices.count { a[it]!=b[it] }==1)
        desc(IntArray(9) { 3 },3,3,-1,-1,-1,-1,a)
        check(a.count { it>=0 }==1 && a[63]>=0)
        desc(IntArray(9) { 3 },3,3,-1,-1,0,0,a)
        check(a.count { it>=0 }==4)
        desc(IntArray(9) { 3 },3,3,0,0,0,0,a)
        desc(IntArray(9) { 3 }.apply { this[4]=4 },3,3,0,0,0,0,b)
        check(a.contentEquals(b)) // hidden ore never changes pixels/cache identity
        desc(IntArray(1) { 0 },1,1,0,0,0,0,a)
        check(a.all { it==-1 })
        val random=Random(713)
        repeat(200) {
            val cols=random.nextInt(1,40); val rows=random.nextInt(1,40)
            val left=random.nextInt(-40,40); val top=random.nextInt(-40,40)
            val raster=IntArray(cols*rows) { random.nextInt(6) }
            val before=raster.copyOf()
            desc(raster,cols,rows,left,top,Math.floorDiv(left,8),Math.floorDiv(top,8),a)
            check(raster.contentEquals(before) && a.all { it in -1..239 })
            desc(raster,cols,rows,left,top,Math.floorDiv(left,8),Math.floorDiv(top,8),b)
            check(a.contentEquals(b))
        }
        check(runCatching { desc(IntArray(1),2,1,0,0,0,0,a) }.isFailure)
        check(runCatching { desc(intArrayOf(6),1,1,0,0,0,0,a) }.isFailure)
    }
    private fun cacheBounds() {
        val released=ArrayList<String>()
        val cache=BoundedAtlasCache<Int,String>(3,10) { released.add(it) }
        check(cache.put(1,"one",3)); check(cache.put(2,"two",3)); check(cache.put(3,"three",3))
        check(cache[1]=="one") // access updates recency
        check(cache.put(4,"four",3)); check(cache[2]==null && released==listOf("two"))
        check(cache.size==3 && cache.bytes==9L)
        check(!cache.put(5,"oversize",11)); check(cache.size==3 && cache.bytes==9L)
        check("oversize" !in released)
        check(cache.put(1,"new-one",2)); check(released.count { it=="one" }==1)
        check(cache.bytes==8L)
        check(cache.remove(3)); check(!cache.remove(3))
        cache.clear(); check(cache.bytes==0L && cache.size==0)
        check(released.toSet()==setOf("one","two","three","four","new-one"))
        check(released.size==5)
        cache.clear(); check(released.size==5)
        val budget=BoundedAtlasCache<Int,Int>(100,PrismaAtlas.DEFAULT_CACHE_BYTES)
        repeat(1_000) { i ->
            check(budget.put(i,i,PrismaAtlas.CHUNK_BYTES))
            check(budget.bytes<=budget.maxBytes && budget.size<=budget.maxEntries)
        }
        check(budget.size==(budget.maxBytes/PrismaAtlas.CHUNK_BYTES).toInt())
        // Counter overflow cannot defeat a Long-sized byte bound.
        val large=BoundedAtlasCache<Int,Int>(2,Long.MAX_VALUE)
        check(large.put(1,1,Long.MAX_VALUE-1)); check(large.put(2,2,Long.MAX_VALUE-1))
        check(large.size==1 && large.bytes==Long.MAX_VALUE-1)
        check(runCatching { BoundedAtlasCache<Int,Int>(0,10) }.isFailure)
        check(runCatching { cache.put(9,"bad",0) }.isFailure)
    }
}
