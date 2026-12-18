// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

fun main() {
    val main=Thread.currentThread()
    val world=Any()
    val planner=EidolithChunkDelta()
    val bounds=EidolithChunkDelta.Bounds(-8,0,24,8)
    val cells=IntArray(bounds.cols*bounds.rows) { Tile.STONE.ordinal }
    val ore=ByteArray(cells.size)
    val mask=PrismaVisibilityMask(BooleanArray(cells.size))
    val empty=EidolithChunkDelta.Known(world,emptyMap())
    class Sample(val serial:Int,val left:Int,val ready:CountDownLatch=CountDownLatch(0))
    val executed=LinkedBlockingQueue<Int>()
    val callbacks=LinkedBlockingQueue<Runnable>()
    val delivered=ArrayList<Pair<Int,EidolithChunkDelta.Chunk>>()
    val worker=Executors.newSingleThreadExecutor { r -> Thread(r,"chunk-proof-worker").apply { isDaemon=true } }
    val held=CountDownLatch(1)
    val heldAgain=CountDownLatch(1)
    val loop=EidolithLatestChunkPlan<Sample,Pair<Int,EidolithChunkDelta.Chunk>>(worker,Executor { callbacks.add(it) },{ sample->
        check(Thread.currentThread()!==main)
        executed.add(sample.serial)
        check(sample.ready.await(4,TimeUnit.SECONDS))
        val p=planner.plan(world,bounds,EidolithChunkDelta.Bounds(sample.left,0,8,8),cells,ore,mask,empty,empty,1)
        sample.serial to p.uploads.single().chunk
    },{ result->
        check(Thread.currentThread()===main)
        delivered.add(result.getOrThrow())
    })
    fun ran(serial:Int) { check(executed.poll(4,TimeUnit.SECONDS)==serial) }
    fun complete() { checkNotNull(callbacks.poll(4,TimeUnit.SECONDS)).run() }
    try {
        val first=loop.start()
        check(loop.offer(first,Sample(1,0,held)))
        ran(1)
        loop.stop(first)
        check(!loop.offer(first,Sample(2,-8))) // Invalid lease callback cannot requeue.
        val resumed=loop.start()
        check(loop.offer(resumed,Sample(3,-8)))
        check(loop.offer(resumed,Sample(4,8)))
        check(executed.isEmpty() && callbacks.isEmpty()) // Both offers pending behind 1; 4 overwrote 3.
        held.countDown()
        complete()
        check(delivered.isEmpty()) // Late pre-pause worker plan cannot reach render.
        ran(4); complete()
        check(delivered==listOf(4 to EidolithChunkDelta.Chunk(1,0)))

        check(loop.offer(resumed,Sample(5,8,heldAgain)))
        ran(5)
        val pan=Sample(6,0)
        check(loop.offer(resumed,pan) && loop.offer(resumed,pan)) // Repeated same immutable offer deduplicated.
        check(executed.isEmpty())
        heldAgain.countDown()
        complete()
        check(delivered.size==1)
        ran(6); complete()
        check(delivered.last()==(6 to EidolithChunkDelta.Chunk(0,0)))
        check(executed.isEmpty() && callbacks.isEmpty())
        loop.stop(first) // Future callback from the previous lifecycle cannot stop this owner.
        check(loop.offer(resumed,Sample(7,-8)))
        ran(7); complete()
        check(delivered.last()==(7 to EidolithChunkDelta.Chunk(-1,0)))
    } finally {
        held.countDown(); heldAgain.countDown(); worker.shutdownNow()
        check(worker.awaitTermination(4,TimeUnit.SECONDS))
    }

    val rejected=EidolithLatestChunkPlan<Int,Int>(Executor { throw RejectedExecutionException() },Executor { callbacks.add(it) },
        { error("Rejected work must not run") },{ check(it.exceptionOrNull() is RejectedExecutionException) })
    val rejectedLease=rejected.start()
    check(rejected.offer(rejectedLease,1) && rejected.offer(rejectedLease,2)) // No permanent busy state.
    val inline=EidolithLatestChunkPlan<Int,Int>(Executor { it.run() },Executor { callbacks.add(it) },
        { error("Inline executor must not run planner on owner") },{ check(it.exceptionOrNull() is IllegalStateException) })
    check(inline.offer(inline.start(),1))
    complete()
    println("EIDOLITH_LATEST_CHUNK_PLAN_PASS: pause/stale/resume, same-world pan overwrite, worker affinity and fallback")
}
