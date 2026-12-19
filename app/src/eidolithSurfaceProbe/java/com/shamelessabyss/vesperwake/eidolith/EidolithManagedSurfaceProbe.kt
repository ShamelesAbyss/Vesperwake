// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.annotation.TargetApi
import android.content.pm.ApplicationInfo
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.DataSpace
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceControl
import android.view.View
import android.view.ViewTreeObserver
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Optional adapter for an actual native implementation; this file never loads or calls a missing JNI symbol. */
internal interface EidolithVulkanProbeWorker {
    interface Session {
        val exported: EidolithOwnedExportPair<HardwareBuffer>
        /** Consult the native recorder's active allocation record, not caller-provided booleans. */
        fun verifyActiveReceipt(receipt: EidolithVulkanExportPolicy.Receipt): Boolean
        /** Native owns generation+ID admission and independently reports actual bytes + producer retirement. */
        fun draw(buffer: HardwareBuffer, generation: Long, frame: Int): EidolithSurfaceProbeFlow.Producer?
        /** Only called before any submit, or after the adapter confirms all compositor reads retired. */
        fun closeReleased()
    }
    fun open(generation: Long, width: Int, height: Int): Session?
}

/** Optional external SCREEN-composition witness. Not PixelCopy of this window's backing Surface. */
internal fun interface EidolithExternalScreenWitness {
    /** Runs from UI; implementation must capture elsewhere and return exact display-pixel ARGB asynchronously. */
    fun capture(rect: Rect, reply: (IntArray?) -> Unit)
}

/**
 * Debug-only, explicit, no gameplay or startup hook. An ordinary owner app omits the external
 * screenshot witness; the standalone result then reports exact RGBA and release, not composition.
 */
@TargetApi(34)
internal class EidolithManagedSurfaceProbe private constructor(
    private val view: View,
    private val worker: Handler,
    private val vulkan: EidolithVulkanProbeWorker,
    private val witness: EidolithExternalScreenWitness?,
    private val target: Target,
    private val generation: Long,
    private val report: (Result) -> Unit,
) {
    enum class Outcome { UNAVAILABLE, FAILED, RAW_AND_RETIREMENT_ONLY, COMPOSED_FIXTURE_VERIFIED }
    data class Result(
        val outcome: Outcome, val reason: String, val gpuExactFrames: Int = 0,
        val composedFrames: Int = 0, val firstSlotReusable: Boolean = false,
        val allRetired: Boolean = false,
        val releaseFailure: EidolithReleaseFenceLedger.Failure? = null,
    )

    private data class Target(val x: Int, val y: Int, val screen: Rect, val display: Int, val rotation: Int)
    private val ui = Handler(Looper.getMainLooper())
    private val live = AtomicBoolean(true)
    private val didReport = AtomicBoolean(false)
    private val safelyDetached = AtomicBoolean(false)
    private val permitReleased = AtomicBoolean(false)
    private val latest = AtomicReference(Result(Outcome.FAILED,"no_worker_evidence_yet"))
    private lateinit var child: SurfaceControl
    private lateinit var tree: ViewTreeObserver
    private val deadlineMs = SystemClock.elapsedRealtime() + 6_000L
    private val watchdog = Runnable { if (!didReport.get()) fail("probe_worker_or_witness_deadline") }
    // Worker only below, except the immutable handle after UI publication.
    private var native: EidolithVulkanProbeWorker.Session? = null
    private var adapter: EidolithSurfaceReleaseFenceAdapter? = null
    private var flow: EidolithSurfaceProbeFlow? = null
    private var gpuFrames = 0
    private var composedFrames = 0
    private var reused = false
    private var retired = false
    private var releaseFailure: EidolithReleaseFenceLedger.Failure? = null
    private val guardLayout = ViewTreeObserver.OnGlobalLayoutListener { if (geometry(view) != target) cancel() }
    private val guardFocus = ViewTreeObserver.OnWindowFocusChangeListener { if (!it) cancel() }
    private val guardAttach = object: View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) = cancel()
    }

    private fun install() {
        val root = checkNotNull(view.rootSurfaceControl)
        view.setBackgroundColor(EidolithSurfaceFixture.BACKDROP)
        child = try {
            SurfaceControl.Builder().setName("Eidolith diagnostic fixture")
                .setBufferSize(EidolithSurfaceFixture.WIDTH, EidolithSurfaceFixture.HEIGHT)
                .setFormat(PixelFormat.TRANSLUCENT).setOpaque(false).setHidden(true).build()
        } catch (_: RuntimeException) {
            safeDetachObserved()
            emit(Result(Outcome.UNAVAILABLE,"view_child_creation_rejected"))
            return
        }
        tree = view.viewTreeObserver.also {
            it.addOnGlobalLayoutListener(guardLayout)
            it.addOnWindowFocusChangeListener(guardFocus)
        }
        view.addOnAttachStateChangeListener(guardAttach)
        val transaction = try { root.buildReparentTransaction(child) } catch (_: RuntimeException) { null }
        if (transaction == null) {
            child.release()
            safeDetachObserved()
            emit(Result(Outcome.UNAVAILABLE, "view_child_reparent_unavailable"))
            return
        }
        val committed = AtomicBoolean(false)
        try {
            transaction.setLayer(child, 10_000).setPosition(child, target.x.toFloat(), target.y.toFloat())
                .setCrop(child, Rect(0,0,EidolithSurfaceFixture.WIDTH,EidolithSurfaceFixture.HEIGHT))
                .setBufferTransform(child, SurfaceControl.BUFFER_TRANSFORM_IDENTITY)
                .setDataSpace(child, DataSpace.DATASPACE_SRGB).setVisibility(child, true)
                .addTransactionCommittedListener({ run -> worker.post(run) }) {
                    if (committed.compareAndSet(false, true)) onAttachedToCompositor()
                }
            if (!root.applyTransactionOnDraw(transaction)) {
                transaction.close()
                child.release()
                safeDetachObserved()
                emit(Result(Outcome.UNAVAILABLE, "view_child_transaction_rejected"))
                return
            }
        } catch (_: RuntimeException) {
            transaction.close()
            // No owner can start without a committed callback; keep unproven resource out of reuse.
            if (!committed.get()) emit(Result(Outcome.FAILED, "view_child_transaction_ambiguous"))
            return
        }
        view.invalidate()
        // A worker blocked inside the native driver cannot cancel its own deadline.
        ui.postDelayed({
            if (!didReport.get()) {
                live.set(false)
                emit(latest.get().copy(outcome=Outcome.FAILED,reason="probe_deadline_no_verified_completion"))
                worker.post { stopOwner() }
            }
        }, 6_100L)
        worker.postDelayed(watchdog, 6_000L)
    }

    /** Main thread, from a diagnostic owner that is pausing/closing or whose target geometry changed. */
    fun cancel() {
        check(Looper.myLooper() === Looper.getMainLooper())
        if (live.getAndSet(false)) worker.post { fail("target_detached_unfocused_or_resized") }
    }

    private fun onAttachedToCompositor() {
        if (!allowed()) { detachUnadopted(); return }
        val session = try { vulkan.open(generation,EidolithSurfaceFixture.WIDTH,EidolithSurfaceFixture.HEIGHT) }
            catch (_: LinkageError) { null }
            catch (_: Exception) { null }
        if (session == null) {
            detachUnadopted()
            emit(Result(Outcome.UNAVAILABLE,"trusted_vulkan_export_not_wired_or_unsupported"))
            return
        }
        native = session
        if (!allowed()) {
            val wasClosed = closeNative()
            detachUnadopted(wasClosed)
            fail("target_inactive_after_unpublished_native_open", stop = false)
            return
        }
        val receipt = session.exported.receipt
        val owner = EidolithSurfaceReleaseFenceAdapter.adoptFromTrustedVulkanRecorder(
            worker, child, generation, EidolithSurfaceFixture.WIDTH,EidolithSurfaceFixture.HEIGHT,
            session.exported, session::verifyActiveReceipt, timeoutMs = 700L,
            onQuarantine = {
                releaseFailure = it
                fail("surface_release_quarantined_${it.name}", stop = false)
            },
            onClosed = ::ownerClosed,
        )
        if (owner == null) {
            // Factory rejected before taking ownership. Recorder can dispose its untouched pair.
            detachUnadopted(closeNative())
            emit(Result(Outcome.UNAVAILABLE,"vulkan_pair_descriptor_or_active_receipt_rejected"))
            return
        }
        adapter = owner
        flow = EidolithSurfaceProbeFlow(generation, listOf(receipt.firstId,receipt.secondId), witness != null)
        if (witness == null) draw(0) else sample(EidolithSurfaceProbeFlow.Step.BACKDROP, null) { draw(0) }
    }

    private fun draw(frame: Int) {
        if (!allowed()) { fail("probe_inactive_before_work"); return }
        val owner = checkNotNull(adapter)
        val write = owner.take() ?: run { fail("write_slot_not_admitted"); return }
        val proof = try { checkNotNull(native).draw(write.buffer,generation,frame) }
            catch (_: LinkageError) { null }
            catch (_: Exception) { null }
        if (proof == null || proof.generation != generation || proof.hardwareId != write.buffer.id ||
            proof.frame != frame || !proof.gpuCompleted || !proof.producerOwnershipReturned) {
            owner.quarantineUncertainProducer()
            fail("producer_completion_or_exclusive_ownership_unknown", stop = false)
            return
        }
        val state = checkNotNull(flow)
        if (!state.gpu(proof) || !allowed()) {
            owner.discardCompletedWrite(write)
            fail(state.reason ?: "probe_inactive_after_native_draw")
            return
        }
        gpuFrames++
        recordProgress("gpu_readback_exact")
        if (!owner.submit(write, producerComplete = true)) {
            owner.quarantineUncertainProducer()
            fail("surface_submit_not_qualified", stop = false)
            return
        }
        val next: () -> Unit = { if (frame == 0) draw(1) else awaitFirstRelease() }
        if (witness == null) worker.postDelayed(next, 100L)
        else sample(if (frame == 0) EidolithSurfaceProbeFlow.Step.SCREEN_A else EidolithSurfaceProbeFlow.Step.SCREEN_B,frame,next)
    }

    private fun awaitFirstRelease() {
        if (!allowed()) { fail("retired_first_slot_not_proven"); return }
        val owner = checkNotNull(adapter)
        val slot = owner.take()
        if (slot == null) { worker.postDelayed(::awaitFirstRelease, 24L); return }
        val valid = checkNotNull(flow).previouslyPresentedSlotReacquired(slot.buffer.id)
        // This proof only acquired a lease; it intentionally performed no producer writes.
        if (!valid || !owner.discardCompletedWrite(slot)) { fail("retired_first_slot_identity_mismatch"); return }
        reused = true
        recordProgress("first_slot_reacquired_after_fence")
        owner.requestClose() // explicit null transaction retires the last current buffer.
    }

    private fun ownerClosed() {
        retired = true
        recordProgress("both_compositor_leases_retired")
        if (!closeNative()) { fail("native_close_after_retirement_failed", stop = false); return }
        safeDetachObserved()
        if (!allowed() || checkNotNull(flow).step == EidolithSurfaceProbeFlow.Step.FAILED) return
        val state = checkNotNull(flow)
        if (!state.ownerClosed()) { fail(state.reason ?: "close_out_of_order"); return }
        if (witness == null) {
            emit(result(Outcome.RAW_AND_RETIREMENT_ONLY,"composition_unverified_no_external_witness"))
        } else sample(EidolithSurfaceProbeFlow.Step.SCREEN_CLEAR, null) {
            emit(result(Outcome.COMPOSED_FIXTURE_VERIFIED,"exact_fixture_pixels_and_both_releases_not_panel_timestamps"))
        }
    }

    private fun sample(step: EidolithSurfaceProbeFlow.Step, index: Int?, next: () -> Unit) {
        val external = checkNotNull(witness)
        if (!allowed()) { fail("external_composition_unverified"); return }
        ui.post sampling@{
            if (!live.get() || geometry(view) != target) { cancel(); return@sampling }
            val delivered = AtomicBoolean(false)
            val settle: (IntArray?) -> Unit = { sample ->
                if (delivered.compareAndSet(false,true)) ui.post received@{
                    if (!live.get() || geometry(view) != target) { cancel(); return@received }
                    // Copy only the exact fixed-size crop; never retain a full screen capture.
                    val exact = sample?.takeIf { it.size == EidolithSurfaceFixture.WIDTH * EidolithSurfaceFixture.HEIGHT }?.copyOf()
                    worker.post verified@{
                        if (!allowed()) { fail("external_composition_unverified"); return@verified }
                        if (exact == null || !EidolithSurfaceFixture.matchesScreen(index,exact)) {
                            worker.postDelayed({ this@EidolithManagedSurfaceProbe.sample(step,index,next) }, 42L)
                        } else {
                            val state = checkNotNull(flow)
                            if (!state.screenshot(generation,step,exact)) fail(state.reason ?: "composed_pixels_mismatch")
                            else {
                                if (index != null) { composedFrames++; recordProgress("external_pixels_match") }
                                next()
                            }
                        }
                    }
                }
            }
            try { external.capture(Rect(target.screen), settle) } catch (_: Exception) { settle(null) }
        }
    }

    private fun fail(reason: String, stop: Boolean = true) {
        live.set(false)
        flow?.fail(reason)
        emit(result(Outcome.FAILED, reason))
        if (stop) stopOwner()
    }

    private fun recordProgress(reason: String) {
        latest.set(result(Outcome.FAILED,reason))
    }

    private fun result(outcome: Outcome, reason: String) =
        Result(outcome,reason,gpuFrames,composedFrames,reused,retired,releaseFailure)

    private fun emit(value: Result) {
        if (!didReport.compareAndSet(false,true)) return
        live.set(false)
        releasePermitIfDone()
        worker.removeCallbacks(watchdog)
        ui.post {
            if (::tree.isInitialized && tree.isAlive) {
                tree.removeOnGlobalLayoutListener(guardLayout)
                tree.removeOnWindowFocusChangeListener(guardFocus)
            }
            view.removeOnAttachStateChangeListener(guardAttach)
            report(value)
        }
    }

    private fun stopOwner() { adapter?.requestClose() }
    private fun closeNative(): Boolean {
        val session = native ?: return true
        return try { session.closeReleased(); native = null; true }
        catch (_: LinkageError) { false } catch (_: Exception) { false }
    }
    private fun detachUnadopted(nativeClosed: Boolean = true) {
        try {
            SurfaceControl.Transaction().use { it.reparent(child,null); it.apply() }
            child.release()
            if (nativeClosed) safeDetachObserved()
        } catch (_: RuntimeException) { /* Indeterminate cleanup stays non-admissible for the process. */ }
    }
    private fun safeDetachObserved() {
        safelyDetached.set(true)
        releasePermitIfDone()
    }
    private fun releasePermitIfDone() {
        if (safelyDetached.get() && didReport.get() && permitReleased.compareAndSet(false,true))
            probeExclusive.set(false)
    }
    private fun allowed() = live.get() && SystemClock.elapsedRealtime() < deadlineMs

    internal companion object {
        private val generations = AtomicLong()
        private val probeExclusive = AtomicBoolean(false)
        private fun geometry(view: View): Target? {
            if (!view.isAttachedToWindow || !view.isShown || !view.hasWindowFocus() || view.alpha != 1f ||
                view.width != EidolithSurfaceFixture.WIDTH || view.height != EidolithSurfaceFixture.HEIGHT) return null
            val matrix = Matrix()
            view.transformMatrixToGlobal(matrix)
            val m = FloatArray(9); matrix.getValues(m)
            if (m[0] != 1f || m[1] != 0f || m[3] != 0f || m[4] != 1f ||
                m[6] != 0f || m[7] != 0f || m[8] != 1f || m[2] % 1f != 0f || m[5] % 1f != 0f) return null
            val clip = Rect()
            if (!view.getLocalVisibleRect(clip) || clip != Rect(0,0,view.width,view.height)) return null
            val surface = IntArray(2); view.getLocationInSurface(surface)
            val screen = IntArray(2); view.getLocationOnScreen(screen)
            val display = view.display ?: return null
            return Target(surface[0],surface[1],Rect(screen[0],screen[1],screen[0]+view.width,screen[1]+view.height),
                display.displayId, display.rotation)
        }

        /** Entry lives only in explicitly opted-in debug source sets. Not a stock launcher. */
        fun start(
            view: View, worker: Handler, explicitlyOptedIn: Boolean,
            vulkan: EidolithVulkanProbeWorker?, externalWitness: EidolithExternalScreenWitness? = null,
            report: (Result) -> Unit,
        ): EidolithManagedSurfaceProbe? {
            check(Looper.myLooper() === Looper.getMainLooper())
            val why = when {
                Build.VERSION.SDK_INT < 34 -> "requires_api34"
                !explicitlyOptedIn || view.context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 -> "not_opted_in_debug"
                worker.looper === Looper.getMainLooper() || !worker.looper.thread.isAlive -> "render_worker_unavailable"
                vulkan == null -> "native_bridge_not_wired"
                view.rootSurfaceControl == null -> "view_root_unavailable"
                else -> null
            }
            if (why != null) { report(Result(Outcome.UNAVAILABLE,why)); return null }
            val target = geometry(view)
            if (target == null || (externalWitness != null && target.display != 0)) {
                report(Result(Outcome.UNAVAILABLE,"target_not_exact_or_display_unsupported")); return null
            }
            if (!probeExclusive.compareAndSet(false,true)) {
                report(Result(Outcome.UNAVAILABLE,"probe_active_or_quarantined")); return null
            }
            val generation = generations.updateAndGet { check(it < Long.MAX_VALUE); it+1 }
            return EidolithManagedSurfaceProbe(view,worker,checkNotNull(vulkan),externalWitness,target,generation,report)
                .also { it.install() }
        }
    }
}
