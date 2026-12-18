// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.Executor

/**
 * Render-owner bridge for prepared Frame arrays to the separate pure chunk planner.
 * Neither a Canvas nor an Android view is borrowed or retained. The bank still
 * owns native resources and must prove exact descriptor/lease identity before draw.
 */
class EidolithChunkRenderHandoff(worker:Executor,ownerDispatch:Executor,
        uploadScope:EidolithChunkDelta.UploadScope=EidolithChunkDelta.UploadScope.GUARD_PREFETCH,
        maxDrawableResidents:Int?=null) {
    class Content internal constructor(
        internal val scope:Any, internal val raster:EidolithChunkDelta.Bounds,
        internal val cells:IntArray, internal val ore:ByteArray, internal val visibility:PrismaVisibilityMask,
    ) {
        /** No packet allocation/hash/full raster traversal in the redraw path. */
        fun matches(worldAndArtwork:Any,left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,
                    ore:ByteArray,visibility:PrismaVisibilityMask):Boolean =
            scope===worldAndArtwork && raster.left==left && raster.top==top &&
                raster.cols==cols && raster.rows==rows && this.cells===cells && this.ore===ore &&
                this.visibility===visibility
    }
    class Prepared internal constructor(val content:Content,val delta:EidolithChunkDelta.Plan)
    private class Request(val content:Content,val visible:EidolithChunkDelta.Bounds,
                          val residents:EidolithChunkDelta.Known,val pending:EidolithChunkDelta.Known,val budget:Int) {
        fun matches(content:Content,left:Int,top:Int,cols:Int,rows:Int,resident:EidolithChunkDelta.Known,
                    waiting:EidolithChunkDelta.Known,budget:Int):Boolean =
            this.content===content && visible.left==left && visible.top==top && visible.cols==cols &&
                visible.rows==rows && residents===resident && pending===waiting && this.budget==budget
    }

    private val owner=Thread.currentThread()
    private val planner=EidolithChunkDelta(uploadScope,maxDrawableResidents)
    private val delivery=EidolithLatestChunkPlan<Request,Prepared>(worker,ownerDispatch,{ request ->
        val packet=request.content
        Prepared(packet,planner.plan(packet.scope,packet.raster,request.visible,packet.cells,packet.ore,
            packet.visibility,request.residents,request.pending,request.budget))
    },{ outcome ->
        ready=outcome.getOrNull()
        failure=outcome.exceptionOrNull()
    })
    private var lease:EidolithLatestChunkPlan.Lease?=null
    private var content:Content?=null
    private var desired:Request?=null
    private var ready:Prepared?=null
    private var failure:Throwable?=null

    /** Call from the Field's owner, separately from starting/closing native resources. */
    fun start() {
        checkOwner()
        revoke()
        lease=delivery.start()
    }

    fun revoke() {
        checkOwner()
        lease?.let(delivery::stop)
        lease=null
        content=null
        desired=null
        ready=null
        failure=null
    }

    /**
     * Borrow only Frame arrays already immutable across threads. Scope must be an
     * opaque identity for this world + installed atlas/lifetime (never terrain epoch).
     * Resident and pending descriptor snapshots must also be immutable and reused
     * by reference until membership/content changes. Fractional camera position
     * is the presenter's concern, not the planner's; offer its rounded tile crop.
     */
    fun offer(scope:Any,left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,ore:ByteArray,
              visibility:PrismaVisibilityMask,screenLeft:Int,screenTop:Int,screenCols:Int,screenRows:Int,
              residents:EidolithChunkDelta.Known,pending:EidolithChunkDelta.Known,budget:Int):Content? {
        checkOwner()
        val active=lease ?: return null
        var packet=content
        if(packet==null || !packet.matches(scope,left,top,cols,rows,cells,ore,visibility)) {
            packet=Content(scope,EidolithChunkDelta.Bounds(left,top,cols,rows),cells,ore,visibility)
            content=packet
        }
        if(desired?.matches(packet,screenLeft,screenTop,screenCols,screenRows,residents,pending,budget)==true)
            return packet
        ready=null
        failure=null
        val request=Request(packet,EidolithChunkDelta.Bounds(screenLeft,screenTop,screenCols,screenRows),
            residents,pending,budget)
        desired=request
        check(delivery.offer(active,request))
        return packet
    }

    /** Read once from the owner before updating its resident/pending tables. */
    fun drainPlan(current:Content?):Prepared? {
        checkOwner()
        val plan=ready ?: return null
        if(content!==current || plan.content!==current) return null
        ready=null
        return plan
    }

    /** A recoverable planning failure leaves canonical Canvas active. */
    fun drainFailure():Throwable? {
        checkOwner()
        val old=failure
        failure=null
        return old
    }
    private fun checkOwner() { check(Thread.currentThread()===owner) }
}
