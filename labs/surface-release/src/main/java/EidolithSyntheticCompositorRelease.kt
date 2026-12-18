// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.hardware.HardwareBuffer
import android.hardware.SyncFence
import android.os.Build
import android.os.Looper
import android.view.SurfaceControl
import java.time.Duration
import java.util.concurrent.Executor

/**
 * Local candidate only. Never allocates, mutates, maps, destroys or reuses a buffer.
 * Caller supplies a dedicated synthetic composition layer and its two immutable buffers,
 * not a View/HWUI texture, and retains them until external lifecycle rules permit cleanup.
 */
internal class EidolithSyntheticCompositorRelease private constructor(
    private val layer:SurfaceControl, private val first:HardwareBuffer, private val second:HardwareBuffer,
    generation:Long, private val waitWorker:Executor
):AutoCloseable {
    private val owner=Thread.currentThread()
    private val ledger=EidolithLayerBufferLedger(generation,first.id,second.id)

    // Prepare a fresh, non-merged single-buffer transaction. Does not apply, show,
    // reparent, draw, write, or retire anything. Owner handles apply/nonapply.
    fun register(transaction:SurfaceControl.Transaction, buffer:HardwareBuffer,
                 knownProducerReady:Boolean):EidolithLayerBufferLedger.Ticket? {
        check(Thread.currentThread()===owner)
        if(!knownProducerReady || !layer.isValid || (buffer!==first && buffer!==second) || buffer.isClosed) return null
        val ticket=ledger.attach(buffer.id) ?: return null
        return try {
            transaction.setBuffer(layer,buffer,null) { fence -> receive(ticket,fence) }
            ticket
        } catch(_:RuntimeException) { ledger.uncertain(ticket);null }
          catch(_:LinkageError) { ledger.uncertain(ticket);null }
    }
    fun provedReleased(ticket:EidolithLayerBufferLedger.Ticket):Boolean=ledger.provedReleased(ticket)
    fun noProofOfTransactionSubmission(ticket:EidolithLayerBufferLedger.Ticket) {
        check(Thread.currentThread()===owner)
        ledger.uncertain(ticket) // Uncertain/no callback never returns it to the admission pool.
    }
    private fun receive(ticket:EidolithLayerBufferLedger.Ticket,fence:SyncFence?) {
        if(fence==null) { ledger.callback(ticket,false);return }
        val valid=runCatching { fence.isValid }.getOrDefault(false)
        if(ledger.callback(ticket,valid)!=EidolithLayerBufferLedger.Result.AwaitingFence) {
            fence.close();return
        }
        try {
            waitWorker.execute {
                fence.use {
                    if(Looper.getMainLooper().thread===Thread.currentThread()) ledger.uncertain(ticket)
                    else {
                        val time=runCatching {
                            if(it.isValid && it.await(Duration.ofMillis(100)) && it.isValid) it.signalTime else -1L
                        }.getOrDefault(-1L)
                        ledger.fenceObserved(ticket,time>0 && time!=Long.MAX_VALUE,time)
                    }
                }
            }
        } catch(_:RuntimeException) { fence.close();ledger.uncertain(ticket) }
    }
    override fun close() {
        check(Thread.currentThread()===owner)
        ledger.stop() // Not a cue to close a pending HardwareBuffer.
    }
    companion object {
        fun open(explicitPrivateSyntheticOptIn:Boolean,layer:SurfaceControl,first:HardwareBuffer,second:HardwareBuffer,
                 generation:Long,waitWorker:Executor):EidolithSyntheticCompositorRelease? {
            if(!explicitPrivateSyntheticOptIn || Build.VERSION.SDK_INT<33 || generation<=0 || !layer.isValid) return null
            return try {
                val need=HardwareBuffer.USAGE_COMPOSER_OVERLAY or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
                fun exact(b:HardwareBuffer)=!b.isClosed && b.width==974 && b.height==654 && b.layers==1 &&
                    b.format==HardwareBuffer.RGBA_8888 && b.usage and need==need
                if(!exact(first) || !exact(second) || first.id==second.id) null
                else EidolithSyntheticCompositorRelease(layer,first,second,generation,waitWorker)
            } catch(_:RuntimeException) { null }
              catch(_:LinkageError) { null }
        }
    }
}
