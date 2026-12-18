// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * Latest-only mailbox between the Field's render owner and a dedicated planning
 * worker. Owns pure plan values, not JNI surfaces or GPU resources.
 * Pass a genuinely separate worker and a dispatcher that marshals to the owner.
 * Do not feed live mutable WorldLane state; offers borrow immutable snapshots.
 */
class EidolithLatestChunkPlan<Input:Any, Output:Any>(
    private val worker:Executor,
    private val ownerDispatch:Executor,
    private val compute:(Input)->Output,
    private val settled:(Result<Output>)->Unit,
) {
    class Lease internal constructor()
    private class Request<Input:Any>(val lease:Lease,val input:Input)
    private val owner=Thread.currentThread()
    private var lease:Lease?=null
    private var desired:Request<Input>?=null
    private var inFlight:Request<Input>?=null

    /** Immediately withdraws old desired work, without waiting for a worker already running. */
    fun start():Lease {
        checkOwner()
        desired=null
        return Lease().also { lease=it }
    }

    fun stop(ending:Lease) {
        checkOwner()
        if(lease!==ending) return
        lease=null
        desired=null
    }

    /**
     * Keep at most one running and one desired request. A newer same-world pan,
     * edit or light snapshot replaces the desired request rather than queueing.
     */
    fun offer(target:Lease,input:Input):Boolean {
        checkOwner()
        if(lease!==target) return false
        if(desired?.input===input) return true
        desired=Request(target,input)
        dispatchLatest()
        return true
    }

    private fun dispatchLatest() {
        val request=desired ?: return
        if(inFlight!=null) return
        inFlight=request
        try {
            worker.execute {
                val outcome = if(Thread.currentThread()===owner) Result.failure(
                    IllegalStateException("Chunk plan executor must not run on the render owner")
                ) else try { Result.success(compute(request.input)) }
                catch(error:RuntimeException) { Result.failure(error) }
                ownerDispatch.execute { accept(request,outcome) }
            }
        } catch(error:RejectedExecutionException) {
            // Preserve Canvas and clear the in-flight slot, including on executor shutdown.
            accept(request,Result.failure(error))
        }
    }

    private fun accept(request:Request<Input>,result:Result<Output>) {
        checkOwner()
        if(inFlight!==request) return
        inFlight=null
        val current=lease===request.lease && desired===request
        if(current) desired=null
        try {
            if(current) settled(result)
        } finally {
            dispatchLatest()
        }
    }
    private fun checkOwner() { check(Thread.currentThread()===owner) }
}
