// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.annotation.TargetApi
import android.hardware.HardwareBuffer
import android.hardware.SyncFence
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceControl
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer
import com.shamelessabyss.vesperwake.eidolith.EidolithReleaseFenceLedger.Failure

/**
 * Diagnostic only. One dedicated child SurfaceControl, never shared with a Surface or UI owner.
 * The caller transfers the child control on successful open(). All methods and callbacks supplied
 * by the caller run on its one render Handler; keep that worker alive until onClosed reports.
 * Output buffers belong to the adapter, not the caller. Do not alias, close or access a buffer
 * except while holding its exact worker write lease. A returned slot is not panel evidence.
 */
@TargetApi(33)
internal class EidolithSurfaceReleaseFenceAdapter private constructor(
    private val worker: Handler,
    private val control: SurfaceControl,
    val origin: Origin,
    buffers: List<HardwareBuffer>,
    generation: Long,
    timeoutMs: Long,
    private val onQuarantine: (Failure) -> Unit,
    private val onClosed: () -> Unit,
) {
    enum class Origin { ANDROID_ALLOCATOR_CONTROL, TRUSTED_VULKAN_RECORDER }
    class Write internal constructor(internal val lease: EidolithReleaseFenceLedger.Lease, val buffer: HardwareBuffer)
    private val owned = buffers.toList()
    private val ledger = EidolithReleaseFenceLedger(generation, timeoutMs, SystemClock::elapsedRealtime)
    private val queueLost = AtomicBoolean(false)
    private var closed = false
    private var cleanupAttempted = false
    private val watchdog = Runnable { advance() }

    fun take(): Write? {
        checkWorker(worker)
        if (closed || !advance()) return null
        val lease = ledger.take() ?: return null
        return Write(lease, owned[lease.slot])
    }

    /**
     * producerComplete must use the caller's independently observed native GPU completion
     * and exclusive producer ownership retirement, even if an optional acquireFence is valid.
     * An acquire fence's validity is not a signal or a substitute for producer completion.
     * Caller owns that optional fence and closes it after this method returns.
     * Do not write this lease again after successful submit or indeterminate transaction failure.
     */
    fun submit(write: Write, producerComplete: Boolean, acquireFence: SyncFence? = null): Boolean {
        checkWorker(worker)
        if (closed || !advance() || !owns(write)) return false
        if (!producerComplete || acquireFence?.isValid == false) return false
        if (!ledger.submitting(write.lease, producerComplete)) return false
        try {
            SurfaceControl.Transaction().use { tx ->
                tx.setBuffer(control, write.buffer, acquireFence, Consumer { fence ->
                    // Binder/platform callback: never wait here. Move ownership of the fence to worker.
                    write.lease.callbackDelivered.set(true)
                    if (!worker.post { receive(write.lease, fence) }) {
                        queueLost.set(true)
                        fence?.close()
                    }
                })
                tx.apply()
            }
        } catch (_: RuntimeException) {
            quarantine(Failure.SUBMIT_INDETERMINATE)
            return false
        }
        return advance()
    }

    /** The admission protocol must prove the producer finished any work on this unpublished slot. */
    fun discardCompletedWrite(write: Write): Boolean {
        checkWorker(worker)
        if (closed || !advance() || !owns(write) || !ledger.discardCompletedWrite(write.lease)) return false
        return advance()
    }

    /** A null replacement begins retirement of the currently submitted buffer, not immediate reuse. */
    fun clear(): Boolean {
        checkWorker(worker)
        if (closed || !advance() || !ledger.clearing()) return false
        try {
            SurfaceControl.Transaction().use { tx -> tx.setBuffer(control, null); tx.apply() }
        } catch (_: RuntimeException) {
            quarantine(Failure.CLEAR_INDETERMINATE)
            return false
        }
        return advance()
    }

    /** No resource may be reused when the producer touched a lease but could not prove retirement. */
    fun quarantineUncertainProducer() {
        checkWorker(worker)
        if (!closed) quarantine(Failure.PRODUCER_UNCERTAIN)
    }

    /** Must be called with no active producer lease unless it will explicitly discard after completion. */
    fun requestClose() {
        checkWorker(worker)
        if (closed || !advance()) return
        ledger.beginClose()
        clear()
    }

    private fun receive(lease: EidolithReleaseFenceLedger.Lease, fence: SyncFence?) {
        checkWorker(worker)
        try {
            if (closed) return
            val released = ledger.callback(lease, validFence = { fence?.isValid == true }) { left ->
                fence != null && fence.await(Duration.ofMillis(left))
            }
            if (!released) quarantine(checkNotNull(ledger.failure))
        } finally {
            fence?.close()
        }
        advance()
    }

    private fun advance(): Boolean {
        if (closed) return false
        if (queueLost.get()) {
            quarantine(Failure.CALLBACK_WORKER_STOPPED)
            return false
        }
        worker.removeCallbacks(watchdog)
        val delay = ledger.timeoutDelayMs()
        if (ledger.quarantined) {
            quarantine(checkNotNull(ledger.failure))
            return false
        }
        if (delay != null && !worker.postDelayed(watchdog, delay)) {
            quarantine(Failure.WATCHDOG_WORKER_STOPPED)
            return false
        }
        if (ledger.releasable()) {
            closed = true
            owned.forEach(HardwareBuffer::close)
            control.release()
            retained = null
            exclusive.set(false)
            onClosed()
            return false
        }
        return true
    }

    private fun owns(write: Write): Boolean =
        owned.getOrNull(write.lease.slot) === write.buffer && !write.buffer.isClosed

    private fun quarantine(reason: Failure) {
        ledger.poison(reason)
        worker.removeCallbacks(watchdog)
        if (cleanupAttempted) return
        cleanupAttempted = true
        // Best-effort blank only. Never release, reuse, or drop the retained ownership on this path.
        try { SurfaceControl.Transaction().use { tx -> tx.setBuffer(control, null); tx.apply() } }
        catch (_: RuntimeException) { /* All resources remain quarantined. */ }
        onQuarantine(checkNotNull(ledger.failure))
    }

    internal companion object {
        private val exclusive = AtomicBoolean(false)
        // Keeps an ambiguous control/buffer pair alive even if the diagnostic owner detaches.
        @Volatile private var retained: EidolithSurfaceReleaseFenceAdapter? = null

        /** A pure Android-allocation control, not compatible with Vulkan-export-only recorders. */
        fun open(
            worker: Handler, control: SurfaceControl, generation: Long,
            width: Int, height: Int, timeoutMs: Long = 500,
            onQuarantine: (Failure) -> Unit, onClosed: () -> Unit,
        ): EidolithSurfaceReleaseFenceAdapter? {
            checkWorker(worker)
            if (Build.VERSION.SDK_INT < 33 || generation <= 0 || !control.isValid ||
                width !in 1..192 || height !in 1..128 || timeoutMs !in 20L..2000L) return null
            val usage = requiredUsage
            if (!exclusive.compareAndSet(false, true)) return null
            val buffers = ArrayList<HardwareBuffer>(2)
            try {
                if (!HardwareBuffer.isSupported(width, height, HardwareBuffer.RGBA_8888, 1, usage)) {
                    exclusive.set(false)
                    return null
                }
                repeat(2) { buffers += HardwareBuffer.create(width, height, HardwareBuffer.RGBA_8888, 1, usage) }
                return EidolithSurfaceReleaseFenceAdapter(worker, control, Origin.ANDROID_ALLOCATOR_CONTROL,
                    buffers, generation, timeoutMs,
                    onQuarantine, onClosed).also { retained = it }
            } catch (_: RuntimeException) {
                buffers.forEach(HardwareBuffer::close)
                exclusive.set(false)
                return null
            }
        }

        private val requiredUsage get() = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or
            HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_COMPOSER_OVERLAY

        /**
         * Call only from the trusted native recorder bridge after it exported both distinct Vulkan
         * allocations and bound their system-wide IDs to one generation in its in-process receipt.
         * IDs are unsigned bits carried through Java long. Not external authentication: successful
         * descriptor checks do not establish Vulkan origin by themselves. Supply a trusted
         * same-worker verifier that confirms the active recorder's two owned IDs and generation.
         * The verifier must only inspect the recorder offer, not close/move either handle.
         *
         * On failure, the child SurfaceControl and both original Java handles remain caller-owned.
         * On success, only those Java handles/control transfer. Any Vulkan images, memory and
         * producer native refs continue to be managed by the recorder's own lifetime protocol.
         */
        @TargetApi(34)
        fun adoptFromTrustedVulkanRecorder(
            worker: Handler, control: SurfaceControl, generation: Long, width: Int, height: Int,
            exported: EidolithOwnedExportPair<HardwareBuffer>,
            verifyActiveRecorderReceipt: (EidolithVulkanExportPolicy.Receipt) -> Boolean,
            timeoutMs: Long = 500, onQuarantine: (Failure) -> Unit, onClosed: () -> Unit,
        ): EidolithSurfaceReleaseFenceAdapter? {
            checkWorker(worker)
            if (Build.VERSION.SDK_INT < 34 || generation <= 0 || !control.isValid ||
                width !in 1..192 || height !in 1..128 || timeoutMs !in 20L..2000L) return null
            return exported.transferWhenAccepted { first, second ->
                fun describe(buffer: HardwareBuffer) = if (buffer.isClosed) null else
                    EidolithVulkanExportPolicy.Description(buffer.id, buffer.width, buffer.height,
                        buffer.format, buffer.layers, buffer.usage, closed = false)
                val compatible = try {
                    val a = describe(first) ?: return@transferWhenAccepted null
                    val b = describe(second) ?: return@transferWhenAccepted null
                    EidolithVulkanExportPolicy.authorize(exported.receipt, generation, a, b, width, height,
                        HardwareBuffer.RGBA_8888, requiredUsage, verifyActiveRecorderReceipt)
                } catch (_: RuntimeException) { false }
                if (!compatible || !exclusive.compareAndSet(false, true)) return@transferWhenAccepted null
                try {
                    EidolithSurfaceReleaseFenceAdapter(worker, control, Origin.TRUSTED_VULKAN_RECORDER,
                        listOf(first, second), generation, timeoutMs, onQuarantine, onClosed)
                        .also { retained = it }
                } catch (_: RuntimeException) {
                    // Nothing was published to the control; caller still owns both original refs.
                    exclusive.set(false)
                    null
                }
            }
        }

        private fun checkWorker(worker: Handler) {
            check(Looper.myLooper() === worker.looper && worker.looper !== Looper.getMainLooper()) {
                "SurfaceControl diagnostics require one non-UI render worker"
            }
        }
    }
}
