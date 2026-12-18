// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

fun main() {
    val owner=Thread.currentThread()
    val jobs=LinkedBlockingQueue<Runnable>()
    val results=LinkedBlockingQueue<Runnable>()
    val issued=AtomicInteger()
    val handoff=EidolithChunkRenderHandoff(Executor { issued.incrementAndGet(); jobs.add(it) },Executor { results.add(it) })
    val scope=Any()
    val tiles=IntArray(24*8) { Tile.STONE.ordinal }
    val ore=ByteArray(tiles.size)
    val lit=PrismaVisibilityMask(BooleanArray(tiles.size))
    val empty=EidolithChunkDelta.Known(scope,emptyMap())
    fun offer(pan:Int=0,cells:IntArray=tiles,look:PrismaVisibilityMask=lit,w:Any=scope,r:EidolithChunkDelta.Known=empty)=
        handoff.offer(w,-8,0,24,8,cells,ore,look,pan,0,8,8,r,empty,1)
    fun finish() {
        val work=checkNotNull(jobs.poll())
        val worker=Thread(work)
        worker.start()
        worker.join(4_000)
        check(!worker.isAlive)
        check(Thread.currentThread()===owner)
        checkNotNull(results.poll()).run()
    }

    check(offer()==null)
    handoff.start()
    val first=checkNotNull(offer())
    check(issued.get()==1 && handoff.drainPlan(first)==null)
    repeat(50_000) {
        check(offer()===first)
        check(first.matches(scope,-8,0,24,8,tiles,ore,lit))
    }
    check(issued.get()==1) // All fractional camera redraws sharing these bounds collapsed.
    finish()
    val firstPlan=checkNotNull(handoff.drainPlan(first))
    check(firstPlan.delta.uploads.single().chunk==EidolithChunkDelta.Chunk(0,0))
    check(handoff.drainPlan(first)==null)
    check(offer(pan=8)===first) // new priority crop, unchanged chunk-texel packet.
    finish()
    check(checkNotNull(handoff.drainPlan(first)).delta.uploads.single().chunk==EidolithChunkDelta.Chunk(1,0))
    val newLight=PrismaVisibilityMask(BooleanArray(tiles.size).apply { this[35]=true })
    val changed=checkNotNull(offer(pan=8,look=newLight))
    check(first!==changed && !first.matches(scope,-8,0,24,8,tiles,ore,newLight))
    handoff.revoke()
    handoff.start()
    val reopened=checkNotNull(offer(pan=-8,look=newLight))
    check(reopened!==changed && handoff.drainPlan(reopened)==null)
    finish() // finish discarded old worker result and issues the new request.
    check(handoff.drainPlan(changed)==null && handoff.drainPlan(reopened)==null)
    finish()
    val reopenedPlan=checkNotNull(handoff.drainPlan(reopened))
    check(reopenedPlan.delta.uploads.single().chunk==EidolithChunkDelta.Chunk(-1,0))
    check(handoff.drainFailure()==null)

    val native=EidolithChunkRenderHandoff(Executor { jobs.add(it) },Executor { results.add(it) },
        EidolithChunkDelta.UploadScope.VISIBLE_ONLY)
    native.start()
    fun nativeOffer(pan:Int,pending:EidolithChunkDelta.Known=empty,budget:Int=3)=checkNotNull(
        native.offer(scope,-8,0,24,8,tiles,ore,lit,pan,0,8,8,empty,pending,budget))
    val nativeContent=nativeOffer(0)
    finish()
    val visibleOnly=checkNotNull(native.drainPlan(nativeContent)).delta.uploads.single()
    check(visibleOnly.chunk==EidolithChunkDelta.Chunk(0,0))
    val waiting=EidolithChunkDelta.Known(scope,mapOf(visibleOnly.chunk to visibleOnly.descriptor))
    check(nativeOffer(8,waiting,budget=0)===nativeContent)
    finish()
    val deferPlan=checkNotNull(native.drainPlan(nativeContent)).delta
    check(deferPlan.discardPending==listOf(visibleOnly.chunk) && deferPlan.uploads.isEmpty())
    check(nativeOffer(8)===nativeContent)
    finish()
    check(checkNotNull(native.drainPlan(nativeContent)).delta.uploads.single().chunk==EidolithChunkDelta.Chunk(1,0))
    check(native.drainFailure()==null)
    println("EIDOLITH_CHUNK_RENDER_HANDOFF_PASS: repeated draw offers, same packet pan, light invalidation and delayed fold")
}
