// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    boundedFoldPreviewResidency()
    stickyConcealmentAcrossChunkSeam()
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
    println("EIDOLITH_CHUNK_DELTA_PASS: visible budget, mining/build borders, empty, ore/light, crop, pan priority, world/queue and bounds")
}

private fun boundedFoldPreviewResidency() {
    val planner=EidolithChunkDelta(visibleTargetCapacity=8)
    val world=Any()
    val raster=EidolithChunkDelta.Bounds(0,0,80,8)
    val screen=EidolithChunkDelta.Bounds(0,0,64,8)
    val cells=IntArray(80*8) { Tile.STONE.ordinal }
    val ore=ByteArray(cells.size)
    val mask=PrismaVisibilityMask(BooleanArray(cells.size))
    val resident=linkedMapOf<EidolithChunkDelta.Chunk,IntArray>()
    var remaining=48
    fun plan(display:EidolithChunkDelta.Bounds=screen, queued:Map<EidolithChunkDelta.Chunk,IntArray> = emptyMap(),
             budget:Int=minOf(remaining,4))=
        planner.plan(world,raster,display,cells,ore,mask,EidolithChunkDelta.Known(world,resident),
            EidolithChunkDelta.Known(world,queued),budget)
    fun commit(p:EidolithChunkDelta.Plan) {
        p.retireResidents.forEach { resident.remove(it) }
        for(u in p.uploads) {
            check(resident.size<8) // No FIFO eviction should be necessary.
            resident[u.chunk]=u.descriptor
            remaining--
        }
    }
    repeat(64) { commit(plan()) }
    check(resident.keys.map { it.x }.sorted()==(0..7).toList() && remaining==40)
    val stale=EidolithChunkDelta.Chunk(9,0)
    check(plan(queued=mapOf(stale to IntArray(64)),budget=0).discardPending==listOf(stale))
    val shifted=EidolithChunkDelta.Bounds(8,0,64,8)
    val pan=plan(shifted)
    check(pan.retireResidents==listOf(EidolithChunkDelta.Chunk(0,0)) &&
        pan.uploads.map { it.chunk }==listOf(EidolithChunkDelta.Chunk(8,0)))
    commit(pan)
    cells[34+3*raster.cols]=Tile.AIR.ordinal
    val edit=plan(shifted)
    check(edit.retireResidents==listOf(EidolithChunkDelta.Chunk(4,0)))
    check(edit.uploads.single().descriptor[3*8+2]==-1)
    commit(edit)
    check(plan(shifted).uploads.isEmpty() && remaining==38)

    // Chunk 0 overlaps the tile crop, but has no material in its only visible column.
    val air=IntArray(cells.size) { Tile.AIR.ordinal }
    air[0]=Tile.STONE.ordinal
    air[8]=Tile.STONE.ordinal
    val edge=EidolithChunkDelta.Bounds(7,0,2,1)
    val noKnown=EidolithChunkDelta.Known(world,emptyMap())
    val present=planner.plan(world,raster,edge,air,ore,mask,noKnown,noKnown,4)
    check(present.uploads.map { it.chunk }==listOf(EidolithChunkDelta.Chunk(1,0)))
    air[8]=Tile.AIR.ordinal
    check(planner.plan(world,raster,edge,air,ore,mask,noKnown,noKnown,4).uploads.isEmpty())
}

private fun stickyConcealmentAcrossChunkSeam() {
    val planner=EidolithChunkDelta(visibleTargetCapacity=3)
    val world=Any()
    val bounds=EidolithChunkDelta.Bounds(0,0,24,8)
    val terrain=IntArray(192) { Tile.STONE.ordinal }.apply {
        this[8]=Tile.LUMEN.ordinal
        this[9]=Tile.AIR.ordinal
    }
    val plain=terrain.copyOf().apply { this[8]=Tile.STONE.ordinal }
    val dark=PrismaVisibilityMask(BooleanArray(192))
    val lit=PrismaVisibilityMask(BooleanArray(192).apply { this[9]=true })
    val hidden=ByteArray(192)
    val natural=hidden.copyOf().apply { this[8]=OreVisibility.NATURAL }
    val empty=EidolithChunkDelta.Known(world,emptyMap())
    fun run(tiles:IntArray=terrain, ore:ByteArray=hidden, mask:PrismaVisibilityMask=lit,
            residents:EidolithChunkDelta.Known=empty, pending:EidolithChunkDelta.Known=empty, budget:Int=0)=
        planner.plan(world,bounds,bounds,tiles,ore,mask,residents,pending,budget)

    val base=run(budget=3)
    val old=base.uploads.associate { it.chunk to it.descriptor }
    val expected=(0..2).map { EidolithChunkDelta.Chunk(it,0) }
    check(old.keys==expected.toSet())
    val ready=EidolithChunkDelta.Known(world,old)
    val same=run(tiles=plain,residents=ready)
    check(same.retireResidents.isEmpty() && same.uploads.isEmpty())
    val unlit=run(ore=natural,mask=dark,residents=ready)
    check(unlit.retireResidents.isEmpty() && unlit.uploads.isEmpty())

    val stale=EidolithChunkDelta.Known(world,mapOf(expected[1] to old.getValue(expected[1])))
    val exhausted=run(ore=natural,residents=ready,pending=stale)
    check(exhausted.retireResidents.toSet()==expected.take(2).toSet())
    check(exhausted.discardPending==listOf(expected[1]) && exhausted.uploads.isEmpty())
    check(run(ore=natural,residents=ready,budget=4).uploads.map { it.chunk }.toSet()==expected.take(2).toSet())
}
