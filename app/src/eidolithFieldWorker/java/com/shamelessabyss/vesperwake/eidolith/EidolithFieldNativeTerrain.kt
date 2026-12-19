// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.content.Context
import com.shamelessabyss.vesperwake.EidolithNativeTargetWitness
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.shamelessabyss.vesperwake.EidolithCandidateProvider
import com.shamelessabyss.vesperwake.EidolithFieldChunkFixture
import com.shamelessabyss.vesperwake.EidolithFieldChunkWorkerEndpoint
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank
import com.shamelessabyss.vesperwake.core.EidolithChunkDelta
import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.nio.ByteBuffer
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Exact optional JNI ABI. Do not load the library on the main thread. */
internal object EidolithFieldNativeTerrain {
    const val PENDING=0
    const val QUEUED_OR_READY=1
    const val CLOSED=2
    const val DEVICE_LOST=-4
    const val QUARANTINED=-6
    const val OPEN_BUSY=-7

    val loaded:Boolean by lazy {
        try {
            System.loadLibrary("vesper_wsi")
            true
        } catch(_:LinkageError) { false }
          catch(_:SecurityException) { false }
    }

    @JvmStatic external fun nativeOpen(artEpoch:Long,surfaceEpoch:Long):Long
    @JvmStatic external fun nativeSubmit(token:Long,bank:ByteBuffer?,descriptors:IntArray):Int
    @JvmStatic external fun nativePoll(token:Long):Int
    @JvmStatic external fun nativeTake(token:Long):HardwareBuffer?
    @JvmStatic external fun nativeClose(token:Long):Int
    @JvmStatic external fun nativeQuarantine(token:Long):Int
}

/**
 * Optional Strata fixture endpoint. UI owns ready/pending lookups; one stable worker
 * owns JNI. Paint never waits or wakes the worker. There is no shared mutable GPU ring.
 */
internal class EidolithFieldNativeEndpoint(
    context:Context,private val artEpoch:Long,
    private val candidateProcessBudget:AtomicInteger?=null
) :
    EidolithFieldChunkWorkerEndpoint,AutoCloseable {
    companion object {
        private const val MAX_PENDING=EidolithChunkDelta.MAX_UPLOADS_PER_PLAN
        const val MAX_RESIDENTS=8
        // Lifetime cap: HWUI may still retain previously published immutable images.
        private const val MAX_PUBLISHED=48
        private const val POLL_MS=12L
        private const val SUBMIT_POLL_LIMIT=120
        private const val CLOSE_POLL_LIMIT=40
    }

    private class Work(val key:EidolithChunkDelta.Chunk,val descriptor:IntArray) {
        val packedKey:Long=(key.x.toLong() shl 32) xor (key.y.toLong() and 0xffffffffL)
        @Volatile var taken=false // Worker completed or picked this exact item.
    }
    private class Scope(val identity:Any,val epoch:Long) {
        @Volatile var work:List<Work> = emptyList() // Immutable, owner publishes only on an edit.
    }
    private class Resident(val work:Work,val bitmap:Bitmap)
    private class Lease(val scope:Scope,val token:Long) {
        var submitted:Work?=null
        var polls=0
        var closePolls=0
        var bankSent=false
    }

    init {
        val admitted=if(candidateProcessBudget==null) EidolithFieldChunkFixture.nativeFixture(context.packageName)
            else EidolithCandidateProvider.active(context.packageName)
        check(admitted && artEpoch>0)
    }
    private val assetManager=context.applicationContext.assets
    private val owner=Handler(Looper.getMainLooper())
    private val nativeWorker=ScheduledThreadPoolExecutor(1) { task ->
        Thread(task,"eidolith-native-terrain-owner").apply { isDaemon=true }
    }.apply {
        setContinueExistingPeriodicTasksAfterShutdownPolicy(false)
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
    }
    private val wakeQueued=AtomicBoolean()
    private val disabled=AtomicBoolean(Build.VERSION.SDK_INT<29)
    @Volatile private var closed=false
    @Volatile private var desired:Scope?=null
    @Volatile private var publishedCount=0
    private var epoch=0L
    private var lease:Lease?=null // Worker-only.
    private val openRetry=EidolithFieldOpenRetry() // Worker-only and scoped to exact owner.
    private var ownerThread:Thread?=null // Worker-only; native TLS must never migrate.
    private val bank=EidolithFieldBank(EidolithTerrainTileBank.BYTE_COUNT) {
        EidolithTerrainTileBank.prepare(assetManager).pixels()
    }
    @Volatile var lastNativeStatus=0
        private set
    private val pending=LinkedHashMap<EidolithChunkDelta.Chunk,Work>(MAX_PENDING)
    private val resident=ArrayList<Resident>(MAX_RESIDENTS)
    // Per endpoint; process reservation headroom is separate. Worker counters
    // are sampled individually, not as one atomic snapshot.
    private class CandidateDrawDiagnostics {
        @Volatile var handlesTaken=0L
        @Volatile var reservationsSpent=0L
        @Volatile var wrapped=0L
        @Volatile var wrapFailures=0L
        var accepted=0L // The remaining counters are UI-owned.
        var droppedScope=0L
        var droppedWork=0L
        var hit=0L
        var keyMiss=0L
        var descriptorMiss=0L
        var refusedLookup=0L
        var frames=0L
        var rawFrames=0L
        var visibleFrames=0L
        var commands=0L
        var visibleCommands=0L
    }
    private val candidateDrawDiagnostics=if(candidateProcessBudget!=null) CandidateDrawDiagnostics() else null
    private var cachedSnapshot:EidolithFieldChunkWorkerEndpoint.Snapshot?=null

    override fun begin(scope:Any) {
        assertUi()
        check(!closed && desired==null && epoch<Long.MAX_VALUE)
        val next=Scope(scope,++epoch)
        desired=next
        rebuild(next)
    }

    override fun snapshot(scope:Any):EidolithFieldChunkWorkerEndpoint.Snapshot {
        assertUi()
        check(desired?.identity===scope)
        return checkNotNull(cachedSnapshot)
    }

    override fun prepared(scope:Any,delta:EidolithChunkDelta.Plan) {
        assertUi()
        val target=desired ?: return
        if(target.identity!==scope) return
        var changed=false
        for(key in delta.retireResidents) changed=resident.removeAll { it.work.key==key } || changed
        for(key in delta.discardPending) changed=(pending.remove(key)!=null) || changed
        if(!closed && !disabled.get() && candidateCapacity()>0) {
            for(upload in delta.uploads) {
                if(pending.size>=MAX_PENDING || publishedCount+pending.size>=MAX_PUBLISHED || pending.size>=candidateCapacity()) break
                if(pending.containsKey(upload.chunk)) continue
                require(upload.descriptor.size==64 && upload.descriptor.any { it>=0 } &&
                    upload.descriptor.all { it in -1 until PrismaAtlas.TERRAIN_COUNT })
                pending[upload.chunk]=Work(upload.chunk,upload.descriptor)
                changed=true
            }
        }
        if(changed) {
            rebuild(target)
            if(pending.isNotEmpty()) signal()
        }
    }

    override fun failed(scope:Any,failure:Throwable) {
        assertUi()
        val target=desired ?: return
        if(target.identity!==scope) return
        disabled.set(true)
        clear(target)
        signal()
    }

    override fun lookup(scope:Any,chunkKey:Long,canonical:IntArray):Bitmap? {
        val stats=candidateDrawDiagnostics
        if(desired?.identity!==scope || disabled.get()) {
            if(stats!=null) stats.refusedLookup++
            return null
        }
        // Fixed upper bound, primitive key comparison; no map boxing or allocations per draw.
        var seenKey=false
        for(i in 0 until resident.size) {
            val value=resident[i]
            if(value.work.packedKey==chunkKey) {
                if(value.work.descriptor.contentEquals(canonical)) {
                    if(stats!=null) stats.hit++
                    return value.bitmap
                }
                seenKey=true
            }
        }
        if(stats!=null) {
            if(seenKey) stats.descriptorMiss++ else stats.keyMiss++
        }
        return null
    }

    override fun terrainDrawn(visibleGpu:Int,gpu:Int,canvasBatches:Int,canvasWarmHits:Int) {
        val stats=candidateDrawDiagnostics ?: return
        stats.frames++
        if(gpu>0) {
            stats.rawFrames++
            stats.commands+=gpu.toLong()
        }
        if(EidolithNativeTargetWitness.visibleDraw(visibleGpu,gpu)) {
            stats.visibleFrames++
            stats.visibleCommands+=visibleGpu.toLong()
        }
    }

    override fun foldHealth():EidolithFieldChunkWorkerEndpoint.FoldHealth? =
        candidateProcessBudget?.let {
            EidolithFieldChunkWorkerEndpoint.FoldHealth(it.get(),disabled.get(),lastNativeStatus)
        }

    override fun diagnostics():String? {
        val budget=candidateProcessBudget ?: return null
        assertUi()
        val d=checkNotNull(candidateDrawDiagnostics)
        return "EIDOLITH candidate: visible Vulkan terrain draw in ${d.visibleFrames}/${d.frames} eligible frames; " +
            "immutable image reservations left: ${budget.get()}; last native status: $lastNativeStatus. Not FPS.\n" +
            "Current endpoint: hardware bitmap recorded in ${d.rawFrames}/${d.frames} eligible frames; " +
            "commands ${d.commands}, visible non-air ${d.visibleCommands}. Not panel presentation.\n" +
            "Image stages: handles ${d.handlesTaken}, reserves ${d.reservationsSpent}, wrapped ${d.wrapped}, " +
            "wrap failures ${d.wrapFailures}, accepted ${d.accepted}, dropped scope/closed ${d.droppedScope}, " +
            "dropped work ${d.droppedWork}, resident ${resident.size}.\n" +
            "Lookups: exact hit ${d.hit}, key miss ${d.keyMiss}, descriptor miss ${d.descriptorMiss}, refused ${d.refusedLookup}."
    }

    override fun retire(scope:Any) {
        assertUi()
        val old=desired ?: return
        if(old.identity!==scope) return
        desired=null
        old.work=emptyList()
        pending.clear()
        resident.clear() // HWUI can still hold immutable Bitmap references; never recycle the bitmap.
        cachedSnapshot=null
        signal()
    }

    override fun close() {
        assertUi()
        if(closed) return
        closed=true
        desired?.let { retire(it.identity) }
        signal()
    }

    // A published image can outlive an Activity in HWUI; reserve once and never refund.
    private fun candidateCapacity()=candidateProcessBudget?.get()?.coerceAtLeast(0) ?: MAX_PUBLISHED

    private fun reserveCandidateImage():Boolean {
        val budget=candidateProcessBudget ?: return true
        while(true) {
            val available=budget.get()
            if(available<=0) return false
            if(budget.compareAndSet(available,available-1)) return true
        }
    }

    private fun rebuild(scope:Scope) {
        scope.work=pending.values.toList()
        val ready=resident.associate { it.work.key to it.work.descriptor }
        val waiting=pending.mapValues { it.value.descriptor }
        val budget=if(disabled.get() || closed) 0 else
            minOf(MAX_PENDING-pending.size,(MAX_PUBLISHED-publishedCount-pending.size).coerceAtLeast(0),candidateCapacity())
        cachedSnapshot=EidolithFieldChunkWorkerEndpoint.Snapshot(EidolithChunkDelta.Known(scope.identity,ready),
            EidolithChunkDelta.Known(scope.identity,waiting),budget)
    }

    private fun clear(scope:Scope) {
        pending.clear()
        resident.clear()
        rebuild(scope)
    }

    private fun signal(delay:Long=0) {
        if(nativeWorker.isShutdown || !wakeQueued.compareAndSet(false,true)) return
        try {
            nativeWorker.schedule({ wakeQueued.set(false); tick() },delay,TimeUnit.MILLISECONDS)
        } catch(_:java.util.concurrent.RejectedExecutionException) {
            wakeQueued.set(false)
        }
    }

    private fun tick() {
        val here=Thread.currentThread()
        if(ownerThread==null) ownerThread=here
        if(ownerThread!==here) {
            terminal(-3)
            nativeWorker.shutdown()
            return // Will not invoke native on the wrong TLS owner.
        }
        var current=lease
        val target=desired
        if(current!=null && (closed || disabled.get() || current.scope!==target)) {
            closeStep(current)
            return
        }
        if(closed || disabled.get()) bank.retire()
        if(closed) { nativeWorker.shutdown(); return }
        if(disabled.get() || target==null) { openRetry.reset(); return }
        val work=current?.submitted ?: target.work.firstOrNull { !it.taken } ?: return
        try {
            if(current==null) {
                if(!openRetry.mayAttempt(target,SystemClock.elapsedRealtime())) {
                    stopBusyOnlyIfCurrent(target)
                    return
                }
                if(!EidolithFieldNativeTerrain.loaded) { terminal(-1); return }
                val token=bank.openIfCurrent({
                    desired===target && !closed && !disabled.get() && target.work.any { it===work }
                }) { EidolithFieldNativeTerrain.nativeOpen(artEpoch,target.epoch) }
                if(token==null) { signal(); return }
                if(token==EidolithFieldNativeTerrain.OPEN_BUSY.toLong()) {
                    // Prior Activity can be healthy with one fence still draining.
                    // No token was granted, so never close or quarantine that owner.
                    if(openRetry.defer(target,desired,SystemClock.elapsedRealtime())) signal(POLL_MS)
                    else stopBusyOnlyIfCurrent(target)
                    return
                }
                openRetry.reset()
                if(token<=0) { terminal(token.toInt()); return }
                current=Lease(target,token)
                lease=current
            }
            if(desired!==target || closed || disabled.get()) { signal(); return }
            if(current.submitted==null) {
                val pixels=if(current.bankSent) null else bank.view()
                if(desired!==target || closed || disabled.get() || target.work.none { it===work }) { signal(); return }
                val status=EidolithFieldNativeTerrain.nativeSubmit(current.token,pixels,work.descriptor)
                when(status) {
                    EidolithFieldNativeTerrain.QUEUED_OR_READY -> {
                        current.submitted=work
                        current.polls=0
                        work.taken=true
                    }
                    EidolithFieldNativeTerrain.PENDING -> {
                        // Our invariant allows no competing work. Bound unexpected BUSY just as a fence.
                        if(++current.polls>=SUBMIT_POLL_LIMIT) terminal(-5)
                    }
                    else -> nativeFailure(current,status)
                }
                signal(POLL_MS)
                return
            }

            when(val status=EidolithFieldNativeTerrain.nativePoll(current.token)) {
                EidolithFieldNativeTerrain.PENDING -> {
                    if(++current.polls>=SUBMIT_POLL_LIMIT) terminal(-5)
                    signal(POLL_MS)
                }
                EidolithFieldNativeTerrain.QUEUED_OR_READY -> {
                    val handle=EidolithFieldNativeTerrain.nativeTake(current.token)
                    if(handle==null) { terminal(-5); return }
                    val stats=candidateDrawDiagnostics
                    if(stats!=null) stats.handlesTaken++
                    current.submitted=null
                    current.bankSent=true
                    current.polls=0
                    val bitmap=try {
                        if(desired===target && !closed && !disabled.get() &&
                            target.work.any { it===work } && publishedCount<MAX_PUBLISHED && reserveCandidateImage()) {
                            if(stats!=null) stats.reservationsSpent++
                            var wrapped:Bitmap?=null
                            try {
                                wrapped=wrap(handle)
                                wrapped
                            } finally {
                                if(stats!=null) {
                                    if(wrapped!=null) stats.wrapped++ else stats.wrapFailures++
                                }
                            }
                        } else null
                    } finally { handle.close() }
                    if(bitmap!=null) {
                        publishedCount++
                        owner.post { accept(target,work,bitmap) }
                    } else if(desired===target && !closed && target.work.any { it===work }) {
                        terminal(-5)
                    }
                    signal()
                }
                else -> nativeFailure(current,status)
            }
        } catch(_:LinkageError) {
            terminal(-1)
        } catch(_:RuntimeException) {
            terminal(-5)
        }
    }

    private fun stopBusyOnlyIfCurrent(target:Scope) {
        // Recheck on the Looper that owns scope changes. If focus or viewport
        // revoked the scope after the worker's check, don't disable the new scope.
        owner.post {
            if(!closed && desired===target) {
                lastNativeStatus=EidolithFieldNativeTerrain.OPEN_BUSY
                disabled.set(true)
                clear(target)
                signal() // Release the worker-owned bank after permanent BUSY refusal.
            }
        }
    }

    private fun closeStep(current:Lease) {
        try {
            val status=EidolithFieldNativeTerrain.nativeClose(current.token)
            if(status==EidolithFieldNativeTerrain.PENDING && ++current.closePolls<CLOSE_POLL_LIMIT) {
                signal(POLL_MS)
                return
            }
            if(status==EidolithFieldNativeTerrain.DEVICE_LOST) terminal(status)
            if(status!=EidolithFieldNativeTerrain.CLOSED && status!=EidolithFieldNativeTerrain.DEVICE_LOST) {
                // Quarantine owns any still-in-flight Vulkan resources; never force destroy.
                EidolithFieldNativeTerrain.nativeQuarantine(current.token)
                terminal(EidolithFieldNativeTerrain.QUARANTINED)
            }
        } catch(_:LinkageError) {
            terminal(-1)
        } catch(_:RuntimeException) {
            terminal(-5)
        }
        lease=null
        signal()
    }

    private fun nativeFailure(current:Lease,status:Int) {
        if(status==EidolithFieldNativeTerrain.DEVICE_LOST || status==EidolithFieldNativeTerrain.QUARANTINED)
            lease=null // Native token has been consumed.
        terminal(status)
    }

    private fun terminal(code:Int) {
        lastNativeStatus=code
        if(disabled.compareAndSet(false,true)) owner.post {
            desired?.let(::clear)
        }
        if(lease!=null) signal() else {
            bank.retire()
            if(closed) signal()
        }
    }

    private fun accept(scope:Scope,work:Work,bitmap:Bitmap) {
        assertUi()
        val stats=candidateDrawDiagnostics
        if(closed || disabled.get() || desired!==scope) {
            if(stats!=null) stats.droppedScope++
            return
        }
        if(pending[work.key]!==work) {
            if(stats!=null) stats.droppedWork++
            return
        }
        if(stats!=null) stats.accepted++
        pending.remove(work.key)
        resident.removeAll { it.work.key==work.key }
        if(resident.size==MAX_RESIDENTS) resident.removeAt(0)
        resident.add(Resident(work,bitmap))
        rebuild(scope)
    }

    private fun wrap(handle:HardwareBuffer):Bitmap? {
        if(Build.VERSION.SDK_INT<29 || handle.width!=PrismaAtlas.CHUNK_PIXELS ||
            handle.height!=PrismaAtlas.CHUNK_PIXELS || handle.layers!=1 || handle.format!=HardwareBuffer.RGBA_8888 ||
            (handle.usage and HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE)==0L) return null
        return Bitmap.wrapHardwareBuffer(handle,ColorSpace.get(ColorSpace.Named.SRGB))?.takeIf {
            it.config==Bitmap.Config.HARDWARE && it.width==PrismaAtlas.CHUNK_PIXELS &&
                it.height==PrismaAtlas.CHUNK_PIXELS && it.isPremultiplied && it.colorSpace?.isSrgb==true
        }?.apply { density=Bitmap.DENSITY_NONE }
    }

    private fun assertUi() { check(Looper.myLooper()==Looper.getMainLooper()) }
}
