// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import com.shamelessabyss.vesperwake.core.EidolithChunkDelta
import com.shamelessabyss.vesperwake.core.EidolithChunkRenderHandoff
import com.shamelessabyss.vesperwake.core.EidolithChunkScreenCrop
import com.shamelessabyss.vesperwake.core.PrismaVisibilityMask
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** UI-owned bank endpoint. May queue worker work, but never waits or touches a Canvas. */
internal interface EidolithFieldChunkWorkerEndpoint {
    data class Snapshot(val resident:EidolithChunkDelta.Known,val pending:EidolithChunkDelta.Known,val budget:Int)
    fun begin(scope:Any)
    fun snapshot(scope:Any):Snapshot
    fun prepared(scope:Any, delta:EidolithChunkDelta.Plan)
    fun failed(scope:Any, failure:Throwable)
    fun lookup(scope:Any,chunkKey:Long,canonical:IntArray):Bitmap?
    fun retire(scope:Any)
    fun terrainChunkDrawn(scope:Any,key:Long,ids:IntArray,dst:Rect,clip:Rect,
                          windowX:Int,windowY:Int,native:Boolean) {}
    fun terrainDrawn(visibleGpu:Int,gpu:Int,canvasBatches:Int,canvasWarmHits:Int) {}
}

/** No ordinary build/provider path. Only the isolated fixed fixture can install a worker endpoint. */
internal object EidolithFieldChunkFixture {
    const val PACKAGE="com.shamelessabyss.vesperwake.eidolithstratalab"
    const val NATIVE_PACKAGE="com.shamelessabyss.vesperwake.preview.eidolith"
    fun nativeFixture(packageName:String)=BuildConfig.DEBUG && BuildConfig.EIDOLITH_FIELD_TERRAIN && packageName==NATIVE_PACKAGE
    fun cpuFixture(packageName:String)=BuildConfig.DEBUG && !BuildConfig.EIDOLITH_FIELD_TERRAIN && packageName==PACKAGE
    const val SEED=8L
    val SLOT=WorldSlot.TWO
    private var factory:(()->EidolithFieldChunkWorkerEndpoint)?=null

    fun install(packageName:String, make:()->EidolithFieldChunkWorkerEndpoint) {
        check((nativeFixture(packageName) || cpuFixture(packageName)) && Looper.myLooper()==Looper.getMainLooper())
        check(factory==null)
        factory=make
    }
    fun remove() {
        check(Looper.myLooper()==Looper.getMainLooper())
        factory=null
    }
    fun bind(packageName:String,slot:WorldSlot):EidolithFieldChunkBinding? {
        if(slot!=SLOT || (!nativeFixture(packageName) && !cpuFixture(packageName))) return null
        return factory?.invoke()?.let(::EidolithFieldChunkBinding)
    }
}

internal class EidolithFieldChunkBinding(private val endpoint:EidolithFieldChunkWorkerEndpoint):
    EidolithReadyTerrainChunks,AutoCloseable {
    private val worker=Executors.newSingleThreadExecutor { task -> Thread(task,"eidolith-chunk-planning").apply { isDaemon=true } }
    private val ui=Handler(Looper.getMainLooper())
    private val handoff=EidolithChunkRenderHandoff(worker,Executor { ui.post(it) })
    private val crop=IntArray(4)
    @Volatile private var knownFixtureSeed=false
    private var scope:Any?=null
    private var drawing:Any?=null
    private var windowX=0
    private var windowY=0
    private var failed=false
    private var closed=false

    /** Called at one-time world load by WorldLane. Never shares Sandbox with the planner. */
    fun worldLoaded(seed:Long) { knownFixtureSeed=seed==EidolithFieldChunkFixture.SEED }

    fun beginDraw(eligible:Boolean,left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,ore:ByteArray,
                  visible:PrismaVisibilityMask?,originX:Float,originY:Float,unit:Float,width:Int,height:Int,locationX:Int=0,locationY:Int=0) {
        drawing=null
        windowX=locationX
        windowY=locationY
        try {
            offerCurrent(eligible,left,top,cols,rows,cells,ore,visible,originX,originY,unit,width,height)
        } catch(failure:RuntimeException) {
            failClosed(failure)
        } catch(failure:LinkageError) {
            failClosed(failure)
        }
    }

    private fun offerCurrent(eligible:Boolean,left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,ore:ByteArray,
                             visible:PrismaVisibilityMask?,originX:Float,originY:Float,unit:Float,width:Int,height:Int) {
        if(closed || failed || !knownFixtureSeed || !eligible || visible==null ||
            !EidolithChunkScreenCrop.write(left,top,cols,rows,originX,originY,unit,width,height,crop)) {
            revoke()
            return
        }
        val owner=scope ?: Any().also { scope=it; handoff.start(); endpoint.begin(it) }
        // Offer the exact current frame before draining; a pending result from a
        // prior crop or visibility state must not reach the endpoint.
        val before=endpoint.snapshot(owner)
        val content=handoff.offer(owner,left,top,cols,rows,cells,ore,visible,crop[0],crop[1],crop[2],crop[3],
            before.resident,before.pending,before.budget) ?: return
        val error=handoff.drainFailure()
        if(error!=null) {
            failClosed(error)
            return
        }
        handoff.drainPlan(content)?.let { endpoint.prepared(owner,it.delta) }
        drawing=owner
    }

    fun recordTerrainDraw(visibleGpu:Int,gpu:Int,canvasBatches:Int,canvasWarmHits:Int) {
        if(drawing==null) return
        try { endpoint.terrainDrawn(visibleGpu,gpu,canvasBatches,canvasWarmHits) }
        catch(failure:RuntimeException) { failClosed(failure) }
        catch(failure:LinkageError) { failClosed(failure) }
    }
    fun endDraw() { drawing=null }
    override fun lookup(worldKey:Long,chunkKey:Long,descriptor:IntArray):Bitmap? {
        val owner=drawing ?: return null
        return try { endpoint.lookup(owner,chunkKey,descriptor) }
        catch(failure:RuntimeException) { failClosed(failure); null }
        catch(failure:LinkageError) { failClosed(failure); null }
    }

    override fun observedChunk(chunkKey:Long,ids:IntArray,destination:Rect,clip:Rect,native:Boolean) {
        val owner=drawing ?: return
        try { endpoint.terrainChunkDrawn(owner,chunkKey,ids,destination,clip,windowX,windowY,native) }
        catch(failure:RuntimeException) { failClosed(failure) }
        catch(failure:LinkageError) { failClosed(failure) }
    }

    fun revoke() {
        drawing=null
        val old=scope ?: return
        scope=null
        handoff.revoke()
        safelyNotify { endpoint.retire(old) }
    }

    private fun failClosed(failure:Throwable) {
        failed=true
        val owner=scope
        if(owner!=null) safelyNotify { endpoint.failed(owner,failure) }
        revoke()
    }

    private inline fun safelyNotify(notify:()->Unit) {
        try { notify() }
        catch(_:RuntimeException) { failed=true }
        catch(_:LinkageError) { failed=true }
    }

    override fun close() {
        if(closed) return
        closed=true
        revoke()
        worker.shutdown()
    }
}
