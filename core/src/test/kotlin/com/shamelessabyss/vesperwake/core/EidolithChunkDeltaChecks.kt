// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    val planner=EidolithChunkDelta()
    val world=Any()
    val other=Any()
    val full=EidolithChunkDelta.Bounds(-8,0,24,8)
    val screen=EidolithChunkDelta.Bounds(0,0,8,8)
    val solid=IntArray(full.cols*full.rows) { Tile.STONE.ordinal }
    val hidden=ByteArray(solid.size)
    val dark=PrismaVisibilityMask(BooleanArray(solid.size))
    val empty=EidolithChunkDelta.Known(world,emptyMap())
    fun known(p:EidolithChunkDelta.Plan,w:Any=world)=EidolithChunkDelta.Known(w,p.uploads.associate { it.chunk to it.descriptor })
    fun run(cells:IntArray=solid,ore:ByteArray=hidden,mask:PrismaVisibilityMask=dark,
            r:EidolithChunkDelta.Known=empty,q:EidolithChunkDelta.Known=empty,budget:Int=2,
            raster:EidolithChunkDelta.Bounds=full,visible:EidolithChunkDelta.Bounds=screen,w:Any=world)=
        planner.plan(w,raster,visible,cells,ore,mask,r,q,budget)

    val original=run(budget=3)
    val center=EidolithChunkDelta.Chunk(0,0)
    val left=EidolithChunkDelta.Chunk(-1,0)
    val right=EidolithChunkDelta.Chunk(1,0)
    check(original.uploads.map { it.chunk }==listOf(center,left,right))
    check(run(budget=1).uploads.single().chunk==center)

    // The capped native endpoint requests only the visible crop without discarding
    // reusable guards already present. The default prefetch path above remains unchanged.
    val finite=EidolithChunkDelta(EidolithChunkDelta.UploadScope.VISIBLE_ONLY)
    val byKey=known(original).descriptors
    fun stock(vararg keys:EidolithChunkDelta.Chunk)=
        EidolithChunkDelta.Known(world,keys.associateWith { byKey.getValue(it) })
    fun visiblePlan(r:EidolithChunkDelta.Known=empty,q:EidolithChunkDelta.Known=empty,
                    visible:EidolithChunkDelta.Bounds=screen,budget:Int=3,cells:IntArray=solid)=
        finite.plan(world,full,visible,cells,hidden,dark,r,q,budget)
    val cold=visiblePlan().uploads
    check(cold.map { it.chunk }==listOf(center))
    check(cold.single().descriptor.contentEquals(byKey.getValue(center)))
    val noGuard=visiblePlan(r=stock(left),q=stock(right))
    check(noGuard.retireResidents.isEmpty() && noGuard.discardPending==listOf(right))
    check(noGuard.uploads.single().chunk==center)
    val rightScreen=EidolithChunkDelta.Bounds(8,0,8,8)
    val panned=visiblePlan(r=stock(center),q=stock(left),visible=rightScreen)
    check(panned.retireResidents.isEmpty() && panned.discardPending==listOf(left))
    check(panned.uploads.single().chunk==right)
    val crossing=EidolithChunkDelta.Bounds(7,0,2,8)
    check(visiblePlan(visible=crossing).uploads.map { it.chunk }.toSet()==setOf(center,right))
    // The centre chunk wins the tie on rank but only AIR crosses the viewport.
    // Its material at x=6 must not consume the only slot needed by x=8.
    val edge=IntArray(solid.size)
    edge[14]=Tile.STONE.ordinal
    edge[16]=Tile.STONE.ordinal
    val one=EidolithChunkDelta(EidolithChunkDelta.UploadScope.VISIBLE_ONLY,1)
    val initialEdge=visiblePlan(cells=edge)
    val oldEdge=known(initialEdge)
    fun clipped(r:EidolithChunkDelta.Known=empty,q:EidolithChunkDelta.Known=empty,budget:Int=1)=
        one.plan(world,full,crossing,edge,hidden,dark,r,q,budget)
    check(clipped().uploads.single().chunk==right) { "air-only intersection consumed visible slot" }
    check(clipped(q=oldEdge,budget=0).discardPending==listOf(center))
    check(clipped(r=oldEdge).retireResidents==listOf(center))
    check(visiblePlan(visible=crossing,cells=edge).uploads.single().chunk==right)
    check(run(visible=crossing,cells=edge).uploads.size==2)
    edge[16]=Tile.AIR.ordinal
    check(clipped().uploads.isEmpty())
    check(clipped(r=oldEdge).retireResidents.isEmpty())
    edge[15]=Tile.STONE.ordinal
    check(clipped(r=oldEdge).uploads.single().chunk==center)
    val hot=visiblePlan(r=stock(center,left),q=stock(right))
    check(hot.retireResidents.isEmpty() && hot.discardPending==listOf(right) && hot.uploads.isEmpty())
    val panReusesGuard=visiblePlan(r=stock(left),visible=EidolithChunkDelta.Bounds(-8,0,8,8))
    check(panReusesGuard.retireResidents.isEmpty() && panReusesGuard.uploads.isEmpty())
    val pendingVisible=visiblePlan(q=stock(center,left))
    check(pendingVisible.discardPending==listOf(left) && pendingVisible.uploads.isEmpty())
    val pendingFull=visiblePlan(q=stock(right),budget=0)
    check(pendingFull.discardPending==listOf(right) && pendingFull.uploads.isEmpty())
    val changedGuard=solid.copyOf().apply { this[0]=Tile.AIR.ordinal }
    val changed=visiblePlan(r=stock(left),cells=changedGuard)
    check(changed.retireResidents==listOf(left) && changed.uploads.single().chunk==center)
    val allVisible=visiblePlan(visible=full)
    check(allVisible.uploads.map { it.chunk }==original.uploads.map { it.chunk })
    println("EIDOLITH_NATIVE_VISIBLE_BUDGET_PASS: 3-to-1 cold requests; pan, cache and fallback scope")
    val residents=known(original)
    check(run(r=residents).uploads.isEmpty() && run(r=residents).retireResidents.isEmpty())
    val inFlight=known(run(budget=1))
    check(run(q=inFlight,budget=1).uploads.single().chunk==left)
    check(run(r=residents,q=inFlight,budget=1).discardPending==listOf(center))

    val mine=solid.copyOf().apply { this[8]=Tile.AIR.ordinal } // x=0, shared boundary with left.
    val afterMine=run(cells=mine,r=residents,q=inFlight,budget=0)
    check(afterMine.retireResidents.toSet()==setOf(center,left))
    check(afterMine.discardPending==listOf(center) && afterMine.uploads.isEmpty())
    val afterBuild=run(r=known(run(cells=mine,budget=3)),budget=2)
    check(afterBuild.retireResidents.toSet()==setOf(center,left))
    check(afterBuild.uploads.map { it.chunk }==listOf(center,left))

    val emptied=solid.copyOf().apply { for(y in 0..7) for(x in 8..15) this[y*24+x]=Tile.AIR.ordinal }
    val allEmpty=run(cells=emptied,r=residents,q=inFlight,budget=3)
    check(center in allEmpty.retireResidents && center in allEmpty.discardPending)
    check(allEmpty.uploads.none { it.chunk==center })

    val besideAir=solid.copyOf().apply { this[8]=Tile.LUMEN.ordinal; this[9]=Tile.AIR.ordinal }
    val disguised=besideAir.copyOf().apply { this[8]=Tile.STONE.ordinal }
    val lit=PrismaVisibilityMask(BooleanArray(solid.size).apply { this[9]=true })
    val stillHidden=run(cells=besideAir,mask=lit,budget=3)
    val disguisedPlan=run(cells=disguised,mask=lit,budget=3)
    check(stillHidden.uploads.zip(disguisedPlan.uploads).all { (a,b)->a.chunk==b.chunk && a.descriptor.contentEquals(b.descriptor) })
    val natural=hidden.copyOf().apply { this[8]=OreVisibility.NATURAL }
    val revealed=run(cells=besideAir,ore=natural,mask=lit,r=known(stillHidden),budget=3)
    check(center in revealed.retireResidents && center in revealed.uploads.map { it.chunk })
    val installed=hidden.copyOf().apply { this[8]=OreVisibility.INSTALLED }
    val torch=run(cells=besideAir,ore=installed,mask=lit,budget=3)
    check(!torch.uploads.first().descriptor.contentEquals(stillHidden.uploads.first().descriptor))
    val darkAgain=run(cells=besideAir,ore=natural,mask=dark,r=known(torch),budget=3)
    check(center in darkAgain.retireResidents) // same terrain/raster; lost visibility alone rejects stale ore.

    val afterWorld=run(r=residents,q=inFlight,w=other,budget=1)
    check(afterWorld.retireResidents.toSet()==setOf(center,left,right))
    check(afterWorld.discardPending==listOf(center) && afterWorld.uploads.single().chunk==center)

    // A cropped chunk's transparent coverage and outside-neighbor edge semantics are part of its identity.
    val crop=EidolithChunkDelta.Bounds(1,0,7,8)
    val clipped=run(cells=IntArray(56) { Tile.STONE.ordinal },ore=ByteArray(56),
        mask=PrismaVisibilityMask(BooleanArray(56)),r=residents,q=known(run(budget=1,visible=EidolithChunkDelta.Bounds(-8,0,8,8))),
        raster=crop,visible=crop)
    check(clipped.retireResidents==listOf(center) && clipped.discardPending==listOf(left))
    check(clipped.uploads.single().descriptor[0]==-1)
    check(original.uploads.first().descriptor[0]>=0) // scratch was not returned by reference.

    val negativeCorner=EidolithChunkDelta.Bounds(Int.MIN_VALUE,Int.MIN_VALUE,1,1)
    val positiveCorner=EidolithChunkDelta.Bounds(Int.MAX_VALUE,Int.MAX_VALUE,1,1)
    for(corner in listOf(negativeCorner,positiveCorner)) {
        val p=run(cells=intArrayOf(Tile.STONE.ordinal),ore=ByteArray(1),mask=PrismaVisibilityMask(BooleanArray(1)),
            raster=corner,visible=corner,budget=1)
        check(p.uploads.single().descriptor.count { it>=0 }==1)
    }

    val wide=EidolithChunkDelta.Bounds(-7,-7,128,128)
    val max=run(cells=IntArray(128*128) { Tile.STONE.ordinal },ore=ByteArray(128*128),
        mask=PrismaVisibilityMask(BooleanArray(128*128)),raster=wide,visible=wide,budget=4)
    check(max.uploads.size==EidolithChunkDelta.MAX_UPLOADS_PER_PLAN)
    check(max.uploads.map { it.chunk }.toSet().size==4)
    check(runCatching { run(budget=5) }.isFailure)
    checkStationaryNativeResidency()
    checkCropRanking()
    println("EIDOLITH_CHUNK_DELTA_PASS: visible budget, mining/build borders, empty, ore/light, crop, pan priority, world/queue and bounds")
}

/** Host regression: real planner; synthetic ordered eight-resident owner, not Vulkan or frame timing. */
private fun checkStationaryNativeResidency() {
    val world=Any()
    val n=PrismaAtlas.CHUNK_TILES
    val raster=EidolithChunkDelta.Bounds(-2*n,-2*n,7*n,7*n)
    val view=EidolithChunkDelta.Bounds(0,0,3*n,3*n)
    val grid=IntArray(raster.cols*raster.rows) { Tile.STONE.ordinal }
    val lit=PrismaVisibilityMask(BooleanArray(grid.size))
    val ore=ByteArray(grid.size)
    val scope=EidolithChunkDelta.UploadScope.VISIBLE_ONLY
    val rankProbe=EidolithChunkDelta(scope)
    val limited=EidolithChunkDelta(scope,8)
    val empty=EidolithChunkDelta.Known(world,emptyMap())
    fun plan(p:EidolithChunkDelta, stable:EidolithChunkDelta.Bounds,
             cache:Map<EidolithChunkDelta.Chunk,IntArray>,budget:Int, pending:EidolithChunkDelta.Known=empty)=
        p.plan(world,raster,stable,grid,ore,lit,EidolithChunkDelta.Known(world,LinkedHashMap(cache)),pending,budget)

    fun apply(p:EidolithChunkDelta.Plan,cache:LinkedHashMap<EidolithChunkDelta.Chunk,IntArray>) {
        p.retireResidents.forEach { cache.remove(it) }
        for(upload in p.uploads) {
            cache.remove(upload.chunk)
            if(cache.size==8) cache.remove(cache.keys.first())
            cache[upload.chunk]=upload.descriptor
        }
    }

    fun fill(p:EidolithChunkDelta,cache:LinkedHashMap<EidolithChunkDelta.Chunk,IntArray> = linkedMapOf()):Int {
        var used=0
        repeat(60) {
            val delta=plan(p,view,cache,minOf(4,48-used))
            apply(delta,cache)
            used+=delta.uploads.size
        }
        return used
    }

    val settled=linkedMapOf<EidolithChunkDelta.Chunk,IntArray>()
    check(fill(rankProbe)==48) // A fixed nine-chunk view ate all 48 uploads under the previous planner.
    check(fill(limited,settled)==8 && settled.size==8)
    val initial=LinkedHashMap(settled)
    check(plan(limited,view,settled,4).uploads.isEmpty())
    val unselected=(0..2).flatMap { y -> (0..2).map { x -> EidolithChunkDelta.Chunk(x,y) } }.single { it !in settled }
    val outside=plan(rankProbe,view,settled,1).uploads.single()
    check(outside.chunk==unselected)
    val pending=EidolithChunkDelta.Known(world,mapOf(outside.chunk to outside.descriptor))
    check(plan(limited,view,settled,0,pending).discardPending==listOf(unselected))

    // Seed wider but off-target old content: a complete fill must not discard selected entries via FIFO.
    val old=linkedMapOf<EidolithChunkDelta.Chunk,IntArray>()
    val start=EidolithChunkDelta.Bounds(-2*n,-2*n,4*n,2*n)
    val stripe=EidolithChunkDelta.Bounds(-2*n,3*n,4*n,n)
    apply(plan(limited,start,old,4),old)
    apply(plan(limited,stripe,old,4),old)
    check(old.size==8)
    val seedMissing=8-old.keys.count { it in initial }
    check(fill(limited,old)==seedMissing && old.keys==initial.keys)
    check(old.all { (k,v) -> v.contentEquals(initial.getValue(k)) })

    // Keep warm residents when a smaller visible crop does not need eviction.
    val narrow=EidolithChunkDelta.Bounds(n,n,n,n)
    val narrowPlan=plan(limited,narrow,settled,4)
    check(narrowPlan.retireResidents.isEmpty() && narrowPlan.uploads.isEmpty())
    apply(narrowPlan,settled)
    check(plan(limited,view,settled,4).uploads.isEmpty())

    // Pan changes membership, and another fixed view converges rather than alternating.
    val pan=EidolithChunkDelta.Bounds(n,0,3*n,3*n)
    val panFirst=plan(limited,pan,settled,4)
    check(panFirst.uploads.any { it.chunk.x==3 })
    apply(panFirst,settled)
    repeat(10) { apply(plan(limited,pan,settled,4),settled) }
    check(settled.size==8 && settled.keys!=initial.keys && plan(limited,pan,settled,4).uploads.isEmpty())
    println("EIDOLITH_STATIONARY_NATIVE_RESIDENCY_PASS: old 48 vs new 8 synthetic publications; warm and panned views converge")
}

/** Independent tile walk, including tied ranks, raster-only changes and stationary edits. */
private fun checkCropRanking() {
    val rng=kotlin.random.Random(17)
    val planner=EidolithChunkDelta()
    val visible=EidolithChunkDelta(EidolithChunkDelta.UploadScope.VISIBLE_ONLY,8)
    repeat(256) { sample ->
        val x=if(sample==0) Int.MIN_VALUE+8 else rng.nextInt(-64,65)
        val y=if(sample==1) Int.MAX_VALUE-48 else rng.nextInt(-64,65)
        val view=EidolithChunkDelta.Bounds(x,y,rng.nextInt(1,33),rng.nextInt(1,33))
        for(pad in listOf(0,8)) {
            val raster=EidolithChunkDelta.Bounds(x-pad,y-pad,view.cols+2*pad,view.rows+2*pad)
            val area=mutableMapOf<EidolithChunkDelta.Chunk,Int>()
            val cells=IntArray(raster.cols*raster.rows) { Tile.STONE.ordinal }
            for(i in cells.indices) {
                val dx=i%raster.cols-pad
                val dy=i/raster.cols-pad
                val key=EidolithChunkDelta.Chunk(Math.floorDiv(x+dx,8),Math.floorDiv(y+dy,8))
                val inside=dx in 0 until view.cols && dy in 0 until view.rows
                area[key]=(area[key] ?: 0)+if(inside) 1 else 0
            }
            val ranked=area.keys.sortedWith(compareBy({ area[it]==0 },{
                kotlin.math.abs(it.x*16L+8-2L*x-view.cols)+kotlin.math.abs(it.y*16L+8-2L*y-view.rows)
            }, { -area.getValue(it) }, { it.y }, { it.x }))
            val world=Any()
            val empty=EidolithChunkDelta.Known(world,emptyMap())
            val dark=PrismaVisibilityMask(BooleanArray(cells.size))
            val ore=ByteArray(cells.size)
            fun uploads(p:EidolithChunkDelta)=p.plan(world,raster.copy(),view.copy(),cells,ore,dark,
                empty,empty,4).uploads.map { it.chunk }
            check(uploads(planner)==ranked.take(4))
            check(uploads(visible)==ranked.filter { area[it]!=0 }.take(4))
            cells.fill(Tile.AIR.ordinal)
            check(uploads(visible).isEmpty() && uploads(planner).isEmpty())
            cells[pad*raster.cols+pad]=Tile.MOSS.ordinal
            check(uploads(visible).single()==EidolithChunkDelta.Chunk(Math.floorDiv(x,8),Math.floorDiv(y,8)))
        }
    }
    println("PASS 512 raster comparisons with exact rank ties, guards and same-crop edits")
}
