// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

private data class LiveRaster(
    val left:Int,val top:Int,val cols:Int,val rows:Int,
    val cells:IntArray,val ore:ByteArray,val visibility:PrismaVisibilityMask,
)

private fun liveRaster(world:Sandbox,left:Int,top:Int):LiveRaster {
    val cols=28;val rows=20
    val light=CaveLight.sample(world,left,top,cols,rows,placedOnly=true)
    val cells=IntArray(cols*rows) { world.tile(left+it%cols,top+it/cols).ordinal }
    val ore=ByteArray(cells.size) { OreVisibility.appearance(world,light,left+it%cols,top+it/cols) }
    val visibility=PrismaVisibilityMask(BooleanArray(cells.size) {
        light.at(left+it%cols,top+it/cols)>0
    })
    return LiveRaster(left,top,cols,rows,cells,ore,visibility)
}

private fun verifyCachedDescriptors(cache:PrismaChunkDescriptorCache,raster:LiveRaster) {
    val masked=PrismaTerrainBuffer().prepare(raster.cells,raster.ore)
    val x0=Math.floorDiv(raster.left,PrismaAtlas.CHUNK_TILES)
    val x1=Math.floorDiv(raster.left+raster.cols-1,PrismaAtlas.CHUNK_TILES)
    val y0=Math.floorDiv(raster.top,PrismaAtlas.CHUNK_TILES)
    val y1=Math.floorDiv(raster.top+raster.rows-1,PrismaAtlas.CHUNK_TILES)
    for(y in y0..y1) for(x in x0..x1) {
        val actual=IntArray(64)
        val expected=IntArray(64)
        cache.write(masked,raster.cols,raster.rows,raster.left,raster.top,x,y,actual,raster.visibility)
        PrismaAtlas.chunkDescriptor(masked,raster.cols,raster.rows,raster.left,raster.top,x,y,
            expected,raster.visibility)
        check(actual.contentEquals(expected)) { "cached descriptor mismatch at chunk ($x,$y)" }
    }
}

private fun sameFrameIgnoringRevision(a:ByteArray,b:ByteArray):Boolean =
    a.size==b.size && a.indices.all { it in 32..39 || a[it]==b[it] }

private fun checkImmutableTokenCache() {
    val cells=IntArray(16*16) { Tile.STONE.ordinal }
    val visibility=PrismaVisibilityMask(BooleanArray(cells.size) { true })
    val cache=PrismaChunkDescriptorCache()
    val token=Any()
    val chunks=listOf(-1,0)
    val before=chunks.map { x -> IntArray(64).also {
        cache.write(cells,16,16,-8,0,x,0,it,visibility,token)
    } }
    chunks.forEach { x -> cache.write(cells,16,16,-8,0,x,0,IntArray(64),visibility,token) }
    check(cache.identityHits==chunks.size.toLong())

    cells[4*16+8]=Tile.AIR.ordinal
    val changedToken=Any()
    val after=chunks.mapIndexed { i,x -> IntArray(64).also { actual ->
        cache.write(cells,16,16,-8,0,x,0,actual,visibility,changedToken)
        val expected=IntArray(64)
        PrismaAtlas.chunkDescriptor(cells,16,16,-8,0,x,0,expected,visibility)
        check(actual.contentEquals(expected))
        check(!actual.contentEquals(before[i])) { "trusted snapshot seam chunk $x stayed stale" }
    } }
    check(after.size==2 && cache.partialHits==2L)

    // Untrusted inputs always use exact content signatures, even if the caller
    // mutates the same array object in place.
    val fallback=PrismaChunkDescriptorCache()
    val mutable=IntArray(16*16) { Tile.STONE.ordinal }
    fallback.write(mutable,16,16,-8,0,0,0,IntArray(64),visibility)
    mutable[4*16+8]=Tile.AIR.ordinal
    val actual=IntArray(64);val expected=IntArray(64)
    fallback.write(mutable,16,16,-8,0,0,0,actual,visibility)
    PrismaAtlas.chunkDescriptor(mutable,16,16,-8,0,0,0,expected,visibility)
    check(actual.contentEquals(expected) && fallback.identityHits==0L)
}

fun main() {
    checkImmutableTokenCache()
    val world=Sandbox.begin(8)
    val cache=PrismaChunkDescriptorCache()
    val source=EidolithLiveSceneSource()
    var request=EidolithLiveSceneSource.Request(1,1,1,1,192,128,8)
    check(source.bind(request))
    var lastVerifiedRevision=0L
    repeat(20) { world.tick() }

    fun capture(left:Int=floor(world.x).toInt()-14,top:Int=floor(world.y).toInt()-10):EidolithLiveSceneSource.Offered {
        val raster=liveRaster(world,left,top)
        verifyCachedDescriptors(cache,raster)
        val light=CaveLight.sample(world,left,top,raster.cols,raster.rows,placedOnly=true)
        val visual=ExpeditionVisual(light,StrataWindow().sample(world,left,raster.cols),
            SurveyorAnimation.frame(world.clockTicks,world.x!=floor(world.x),!world.isGrounded,
                false,true),false,world.ownsMossboundPick,Tile.AIR,false,0f,
            world.count(Tile.MOSS),world.count(Tile.EARTH),world.count(Tile.STONE),world.count(Tile.LUMEN))
        source.publish(request.viewport,left,top,raster.cols,raster.rows,raster.cells,raster.ore,
            raster.visibility,world.x,world.y,world.x,world.y,null,null,3,3,visual)
        val offered=checkNotNull(source.take(request))
        check(EidolithSceneTuple.matches(offered.packet,offered.key))
        check(offered.expedition!=null)
        lastVerifiedRevision=offered.key.frameRevision
        return offered
    }

    val baseline=capture()
    verifyCachedDescriptors(cache,liveRaster(world,floor(world.x).toInt()-14,floor(world.y).toInt()-10))
    check(cache.unchangedHits>0) { "unchanged chunk descriptors were not reused" }

    val target=checkNotNull(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine)
    check(target.x==0) { "Seed 8 seam target moved from x=0" }
    val minedTile=world.tile(target.x,target.y)
    val initialCount=world.count(minedTile)
    val initialEpoch=world.terrainEpoch
    val leftChunk=Math.floorDiv(target.x-1,PrismaAtlas.CHUNK_TILES)
    val rightChunk=Math.floorDiv(target.x,PrismaAtlas.CHUNK_TILES)
    val chunkY=Math.floorDiv(target.y,PrismaAtlas.CHUNK_TILES)
    fun seamDescriptors():Pair<IntArray,IntArray> {
        val raster=liveRaster(world,floor(world.x).toInt()-14,floor(world.y).toInt()-10)
        val masked=PrismaTerrainBuffer().prepare(raster.cells,raster.ore)
        val left=IntArray(64);val right=IntArray(64)
        cache.write(masked,raster.cols,raster.rows,raster.left,raster.top,leftChunk,chunkY,left,raster.visibility)
        cache.write(masked,raster.cols,raster.rows,raster.left,raster.top,rightChunk,chunkY,right,raster.visibility)
        val leftReference=IntArray(64);val rightReference=IntArray(64)
        PrismaAtlas.chunkDescriptor(masked,raster.cols,raster.rows,raster.left,raster.top,
            leftChunk,chunkY,leftReference,raster.visibility)
        PrismaAtlas.chunkDescriptor(masked,raster.cols,raster.rows,raster.left,raster.top,
            rightChunk,chunkY,rightReference,raster.visibility)
        check(left.contentEquals(leftReference)&&right.contentEquals(rightReference))
        return left to right
    }
    val beforeSeam=seamDescriptors()
    repeat(world.requiredMiningTicks(minedTile)) { tick ->
        if(tick>0) world.tick()
        val result=world.workMine(target.x,target.y)
        if(tick==world.requiredMiningTicks(minedTile)-1) check(result==MineResult.MINED)
        else check(result==MineResult.WORKING)
    }
    check(world.tile(target.x,target.y)==Tile.AIR)
    check(world.count(minedTile)==initialCount+1 && world.terrainEpoch==initialEpoch+1)
    val afterMine=capture()
    val minedSeam=seamDescriptors()
    check(!beforeSeam.first.contentEquals(minedSeam.first)) { "left chunk seam bevel stayed stale after mine" }
    check(!beforeSeam.second.contentEquals(minedSeam.second)) { "right chunk changed cell stayed stale after mine" }
    check(!sameFrameIgnoringRevision(baseline.packet,afterMine.packet)) {
        "the next verified EWS1 frame did not show the mined edit"
    }

    check(world.place(target.x,target.y,minedTile))
    check(!world.place(target.x,target.y,minedTile))
    check(world.count(minedTile)==initialCount && world.terrainEpoch==initialEpoch+2)
    val restored=capture()
    check(sameFrameIgnoringRevision(baseline.packet,restored.packet)) {
        "placing the block back did not restore the original render descriptor"
    }
    repeat(3) {
        val epoch=world.terrainEpoch
        val stock=world.count(minedTile)
        val miningTicks=world.requiredMiningTicks(minedTile)
        world.tick()
        repeat(miningTicks) { tick ->
            if(tick>0) world.tick()
            val result=world.workMine(target.x,target.y)
            if(tick==miningTicks-1) check(result==MineResult.MINED)
            else check(result==MineResult.WORKING)
        }
        check(world.count(minedTile)==stock+1 && world.terrainEpoch==epoch+1)
        val immediateMine=capture()
        check(!sameFrameIgnoringRevision(restored.packet,immediateMine.packet))
        check(world.place(target.x,target.y,minedTile))
        check(!world.place(target.x,target.y,minedTile))
        check(world.count(minedTile)==stock && world.terrainEpoch==epoch+2)
        val immediatePlace=capture()
        check(sameFrameIgnoringRevision(restored.packet,immediatePlace.packet))
    }
    check(cache.partialHits>0 && cache.recomputedCells>0)

    // Move across multiple chunk boundaries while comparing every cached chunk to
    // the unchanged full descriptor oracle used by the pre-cache implementation.
    repeat(54) { i ->
        world.tick(Input(move=1))
        if(i%3==2) capture()
    }

    // Queue/back-pressure proof: emulate a renderer that consumes nothing while
    // 128 newer world frames arrive. The producer retains only the newest offer.
    val oldRequest=request
    val beforeSlowRenderer=lastVerifiedRevision
    val pendingLeft=floor(world.x).toInt()-14;val pendingTop=floor(world.y).toInt()-10
    val pending=liveRaster(world,pendingLeft,pendingTop)
    source.publish(request.viewport,pendingLeft,pendingTop,pending.cols,pending.rows,pending.cells,
        pending.ore,pending.visibility,world.x,world.y,world.x,world.y,null,null,3,3)
    request=EidolithLiveSceneSource.Request(1,2,2,1,160,112,10)
    check(source.bind(request))
    check(source.take(oldRequest)==null) { "stale frame survived world/viewport rebinding" }
    repeat(128) { i ->
        world.tick(Input(move=if(i%2==0) 1 else -1))
        val x=floor(world.x).toInt()-14;val y=floor(world.y).toInt()-10
        val raster=liveRaster(world,x,y)
        source.publish(request.viewport,x,y,raster.cols,raster.rows,raster.cells,raster.ore,
            raster.visibility,world.x,world.y,world.x,world.y,null,null,3,3)
    }
    val newest=checkNotNull(source.take(request))
    check(newest.key.frameRevision==beforeSlowRenderer+128L+1L) {
        "slow-renderer backlog did not collapse to its newest frame"
    }
    check(source.take(request)==null) { "producer retained a queued stale frame" }
    check(EidolithSceneTuple.matches(newest.packet,newest.key))

    println("EXPEDITION_LIVE_PATH_PASS: movement, rapid seam mine/place, exactly-once inventory, incremental descriptors, latest-only backpressure")
    println("DESCRIPTOR_CACHE unchanged=${cache.unchangedHits} partial=${cache.partialHits} full=${cache.fullBuilds} updatedCells=${cache.recomputedCells}")
}
