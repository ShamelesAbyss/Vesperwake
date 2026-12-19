package com.shamelessabyss.vesperwake.core

import kotlin.random.Random

/** Parent can call PrismaAtlasChecks.run() from the existing central check, unchanged here. */
object PrismaAtlasChecks {
    @JvmStatic fun main(args:Array<String>) { run() }
    fun run() {
        metadata()
        connectivity()
        invalidation()
        PrismaDescriptorChecks.run()
        oreVisibility()
        admission()
        PrismaAdmissionFrameChecks.run()
        cacheBounds()
        println("PRISMA: 240 regions, 24 frames, 16 connections, immutable lit/exposed ore masking, exact edit invalidation, bounded builds, stable wide-pan admission, byte/entry LRU bounds")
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
        val poseRanges=listOf(0..3,4..11,12..13,14..17,18..19,20..21,22..23)
        for((i,pose) in SurveyorPose.entries.withIndex()) {
            val reached=HashSet<Int>()
            for(tick in -200L..200L) {
                val frame=PrismaAtlas.animationFrame(pose,tick)
                check(frame in poseRanges[i]); reached.add(frame)
            }
            check(reached==poseRanges[i].toSet())
        }
        for(id in 0 until PrismaAtlas.SURVEYOR_COUNT) {
            val r=PrismaAtlas.surveyor(id)
            check(r.asset==PrismaAtlas.SURVEYOR_ASSET && r.width==32 && r.height==48)
            check(r.anchorX==16 && r.anchorY==24)
            check(r.left+r.width+2<=PrismaAtlas.SURVEYOR_WIDTH)
            check(r.top+r.height+2<=PrismaAtlas.SURVEYOR_HEIGHT)
        }
        check(PrismaAtlas.variant(Int.MIN_VALUE,Int.MAX_VALUE,3) in 0..2)
        check(runCatching { PrismaAtlas.terrainId(0,15,0) }.isFailure)
        check(runCatching { PrismaAtlas.terrain(240) }.isFailure)
        check(runCatching { PrismaAtlas.surveyor(24) }.isFailure)
        // Published #71 first 18 retain exact source regions and anchors.
        check(PrismaAtlas.LEGACY_SURVEYOR_COUNT==18 && PrismaAtlas.SURVEYOR_COUNT==24)
        check(PrismaAtlas.SURVEYOR_WIDTH==324 && PrismaAtlas.SURVEYOR_HEIGHT==156)
        for(id in 0 until 18) {
            val r=PrismaAtlas.surveyor(id)
            check(r.left==id%9*36+2 && r.top==id/9*52+2)
            check(r.width==32 && r.height==48 && r.anchorX==16 && r.anchorY==24)
        }
        SurveyorAnimationChecks.run()
        SurveyorFlightChecks.run()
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
    private fun oreVisibility() {
        val stone=IntArray(9) { 3 }.apply { this[1]=0 }
        val ore=stone.copyOf().apply { this[4]=4 }
        val dark=PrismaVisibilityMask(BooleanArray(9))
        val source=BooleanArray(9)
        val frozen=PrismaVisibilityMask(source)
        source[1]=true
        check(!frozen.isLit(1)) // constructor copies, no mutable backing array escapes
        check(!PrismaAtlas.isOreVisible(ore,3,3,1,1,dark))
        check(PrismaAtlas.renderMaterial(ore,3,3,1,1,dark)==3)
        check(PrismaAtlas.renderMaterial(ore,3,3,1,1)==4) // compatible default
        for(y in 0..2) for(x in 0..2)
            check(PrismaAtlas.mask(ore,3,3,x,y,dark)==PrismaAtlas.mask(stone,3,3,x,y,dark))
        val a=IntArray(64); val b=IntArray(64)
        PrismaAtlas.chunkDescriptor(stone,3,3,-1,-1,0,0,a,dark)
        PrismaAtlas.chunkDescriptor(ore,3,3,-1,-1,0,0,b,dark)
        check(a.contentEquals(b)) // stone identity includes variants and neighbor seams
        val airLit=PrismaVisibilityMask(BooleanArray(9).apply { this[1]=true })
        val cellLit=PrismaVisibilityMask(BooleanArray(9).apply { this[4]=true })
        check(PrismaAtlas.isOreVisible(ore,3,3,1,1,airLit))
        check(PrismaAtlas.isOreVisible(ore,3,3,1,1,cellLit))
        val solidLit=PrismaVisibilityMask(BooleanArray(9).apply { this[5]=true })
        val diagonalLit=PrismaVisibilityMask(BooleanArray(9).apply { this[0]=true })
        check(!PrismaAtlas.isOreVisible(ore,3,3,1,1,solidLit))
        check(!PrismaAtlas.isOreVisible(ore,3,3,1,1,diagonalLit))
        PrismaAtlas.chunkDescriptor(ore,3,3,-1,-1,0,0,b,airLit)
        check(!a.contentEquals(b)) // visibility changes invalidate cached sprites
        val enclosed=ore.copyOf().apply { this[1]=3 }
        check(!PrismaAtlas.isOreVisible(enclosed,3,3,1,1,cellLit))
        check(PrismaAtlas.renderMaterial(intArrayOf(4),1,1,0,0,PrismaVisibilityMask(booleanArrayOf(true)))==3)
        check(ore[4]==4 && stone[4]==3)
        check(runCatching { PrismaAtlas.renderMaterial(ore,3,3,1,1,PrismaVisibilityMask(BooleanArray(8))) }.isFailure)
    }
    private fun admission() {
        val wide=(0L until 64L).toList()
        val resident=(40L until 64L).toSet()
        val protected=PrismaFrameAdmission(wide,resident,24,PrismaAtlas.DEFAULT_CACHE_BYTES)
        check(protected.capacity==24)
        check(resident.all { protected.admits(it) })
        check((0L until 40L).none { protected.admits(it) })
        check(!protected.tryBuild(0L) && protected.builds==0)
        check(protected.tryBuild(40L) && protected.tryBuild(41L))
        check(!protected.tryBuild(42L) && protected.builds==2)
        val tiny=PrismaFrameAdmission(wide,emptySet(),24,PrismaAtlas.CHUNK_BYTES-1)
        check(tiny.capacity==0 && !tiny.tryBuild(0L))
        val byteBound=PrismaFrameAdmission(wide,emptySet(),24,PrismaAtlas.CHUNK_BYTES*3)
        check(byteBound.capacity==3 && wide.count { byteBound.admits(it) }==3)
        val noBuild=PrismaFrameAdmission(wide,emptySet(),24,PrismaAtlas.DEFAULT_CACHE_BYTES,0)
        check(!noBuild.tryBuild(0L))
        // Simulated all-solid wide view: cold build count never exceeds two,
        // resident storage remains bounded, and overflow never allocates a chunk.
        val cache=BoundedAtlasCache<Long,Long>(24,PrismaAtlas.DEFAULT_CACHE_BYTES)
        fun frame(view:List<Long>):Pair<Int,Int> {
            val before=cache.keysSnapshot()
            val policy=PrismaFrameAdmission(view,before,cache.maxEntries,cache.maxBytes)
            before.filterNot { policy.admits(it) }.forEach { cache.remove(it) }
            var hits=0
            for(key in view) {
                if(cache[key]!=null) hits++
                else if(policy.tryBuild(key)) check(cache.put(key,key,PrismaAtlas.CHUNK_BYTES))
            }
            check(policy.builds<=2 && cache.size<=24 && cache.bytes<=PrismaAtlas.DEFAULT_CACHE_BYTES)
            check(before.intersect(view.toSet()).all { cache[it]!=null })
            return hits to policy.builds
        }
        repeat(12) { check(frame(wide).second==2) }
        check(frame(wide)==(24 to 0))
        // New scan-prefix chunks must not evict later warm visible residents.
        for(offset in 1L..80L) {
            val view=(offset until offset+64).toList()
            frame(view)
            check(frame(view)==(24 to 0))
        }
        check(runCatching { PrismaFrameAdmission(wide,emptySet(),0,1) }.isFailure)
        check(runCatching { PrismaFrameAdmission(wide,emptySet(),1,0) }.isFailure)
        check(runCatching { PrismaFrameAdmission(wide,emptySet(),1,1,-1) }.isFailure)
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
