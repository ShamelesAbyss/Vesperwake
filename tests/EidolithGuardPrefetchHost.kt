// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    val planner=EidolithChunkDelta()
    val world=Any()
    val full=EidolithChunkDelta.Bounds(-8,0,80,8)
    val screen=EidolithChunkDelta.Bounds(0,0,64,8)
    val dark=PrismaVisibilityMask(BooleanArray(640))
    val stock=IntArray(640) { Tile.STONE.ordinal }
    val hidden=ByteArray(640)
    val empty=EidolithChunkDelta.Known(world,emptyMap())
    fun run(r:EidolithChunkDelta.Known=empty,q:EidolithChunkDelta.Known=empty,budget:Int=4,
            cells:IntArray=stock,ore:ByteArray=hidden,mask:PrismaVisibilityMask=dark)=
        planner.plan(world,full,screen,cells,ore,mask,r,q,budget)
    fun key(x:Int)=EidolithChunkDelta.Chunk(x,0)
    val resident=linkedMapOf<EidolithChunkDelta.Chunk,IntArray>()
    repeat(2) {
        val next=run(r=EidolithChunkDelta.Known(world,resident))
        check(next.uploads.size==4 && next.retireResidents.isEmpty())
        next.uploads.forEach { check(it.chunk.x in 0..7); resident[it.chunk]=it.descriptor }
    }
    check(resident.keys==((0..7).map(::key).toSet()))
    val guards=run(r=EidolithChunkDelta.Known(world,resident))
    check(guards.uploads.map { it.chunk }==listOf(key(-1),key(8)))
    check(guards.retireResidents.isEmpty())
    val pending=EidolithChunkDelta.Known(world,guards.uploads.associate { it.chunk to it.descriptor })
    check(run(r=EidolithChunkDelta.Known(world,resident),q=pending,budget=0).discardPending.isEmpty())
    val smaller=EidolithChunkDelta.Bounds(0,0,64,8)
    val cropped=planner.plan(world,smaller,smaller,IntArray(512) { Tile.STONE.ordinal },ByteArray(512),
        PrismaVisibilityMask(BooleanArray(512)),empty,pending,0)
    check(cropped.discardPending==listOf(key(-1),key(8)) && cropped.uploads.isEmpty())
    val lampEdge=stock.copyOf().apply { this[8]=Tile.LUMEN.ordinal; this[9]=Tile.AIR.ordinal }
    val ordinary=lampEdge.copyOf().apply { this[8]=Tile.STONE.ordinal }
    val natural=hidden.copyOf().apply { this[8]=OreVisibility.NATURAL }
    val lit=PrismaVisibilityMask(BooleanArray(640).apply { this[9]=true })
    val local=EidolithChunkDelta.Bounds(0,0,8,8)
    val lead=planner.plan(world,full,local,ordinary,hidden,dark,empty,empty,1).uploads.single()
    check(lead.chunk==key(0))
    val edgeQueue=EidolithChunkDelta.Known(world,mapOf(lead.chunk to lead.descriptor))
    check(run(q=edgeQueue,cells=lampEdge,ore=natural,mask=dark,budget=0).discardPending.isEmpty())
    check(run(q=edgeQueue,cells=lampEdge,ore=natural,mask=lit,budget=0).discardPending==listOf(key(0)))
    println("CONVERGENCE_GUARD_PREFETCH_PASS: eight visible, two eligible guards, crop and ore reveal cancel stale work")
}
