// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * UI-thread-only sequencer for a future opt-in viewport. Return commands to one
 * fixed worker thread (the diagnostic JNI session is thread-local) and marshal
 * their results back to the UI. This class does not open a renderer or own a
 * native window. Keep the actual surface leased until closing is acknowledged.
 */
class EidolithViewportWorkerSequence(
    optedIn: Boolean = false,
    qualifiedBackend: Boolean = false,
) {
    sealed class Command(val lease: EidolithViewportAdmission.Lease) {
        class Open internal constructor(lease: EidolithViewportAdmission.Lease) : Command(lease)
        class Submit internal constructor(lease: EidolithViewportAdmission.Lease, val sequence: Long) : Command(lease)
        class Close internal constructor(lease: EidolithViewportAdmission.Lease) : Command(lease)
    }

    private val admission = EidolithViewportAdmission(optedIn, qualifiedBackend)
    private var lease: EidolithViewportAdmission.Lease? = null
    private var outstanding: Command? = null
    private var opened = false
    private var lastSequence = 0L
    private var frame: Command.Submit? = null
    private var sampledFrame = false

    val requiresCanvas: Boolean get() = admission.requiresCanvas
    val lockedToCanvas: Boolean get() = admission.lockedToCanvas

    fun surfaceAvailable(generation: Long) {
        admission.surfaceAvailable(generation)
        abandonRetiringFrame()
    }

    fun surfaceDestroyed(generation: Long) {
        admission.surfaceDestroyed(generation)
        abandonRetiringFrame()
    }

    /** Poll after a lifecycle event or worker acknowledgment. Never overlap worker commands. */
    fun lifecycleCommand(): Command? {
        if (outstanding != null) return null
        admission.retirementRequired()?.let { return Command.Close(it).also { command -> outstanding = command } }
        if (lease != null) return null
        val next = admission.tryOpen() ?: return null
        lease = next
        lastSequence = 0
        return Command.Open(next).also { outstanding = it }
    }

    fun opened(command: Command.Open, failure: EidolithViewportAdmission.Failure? = null) {
        if (!complete(command)) return
        if (failure != null) admission.failed(command.lease, failure)
        opened = failure == null && admission.retirementRequired() == null
    }

    /** Backpressure: submit only after the prior worker result AND paired texture observation. */
    fun submit(): Command.Submit? {
        val current = lease ?: return null
        if (!opened || admission.retirementRequired() != null || outstanding != null || frame != null ||
            lastSequence == Long.MAX_VALUE) return null
        val command = Command.Submit(current, ++lastSequence)
        frame = command
        sampledFrame = false
        outstanding = command
        return command
    }

    fun submitted(command: Command.Submit, failure: EidolithViewportAdmission.Failure? = null) {
        if (!complete(command)) return
        if (failure != null) admission.failed(command.lease, failure)
        abandonRetiringFrame()
        finishFrame()
    }

    /**
     * Call only with an observation correlated to this submitted frame and the
     * actual texture generation. Do not treat an untagged texture callback or
     * timestamp alone as a frame identity. Observations may arrive before JNI returns.
     */
    fun frameObserved(command: Command.Submit) {
        if (frame !== command || admission.retirementRequired() != null) return
        sampledFrame = true
        finishFrame()
    }

    /** A caller-owned deadline expired. Teardown still waits for native worker return. */
    fun frameTimedOut(command: Command.Submit) {
        if (frame !== command) return
        admission.failed(command.lease, EidolithViewportAdmission.Failure.SUBMIT_TIMEOUT)
        abandonRetiringFrame()
    }

    /** Acknowledge only after native close and owned surface release are complete. */
    fun closed(command: Command.Close) {
        if (!complete(command)) return
        admission.retired(command.lease)
        lease = null
        opened = false
    }

    private fun complete(command: Command): Boolean {
        if (outstanding !== command) return false
        outstanding = null
        return true
    }

    private fun abandonRetiringFrame() {
        if (admission.retirementRequired() != null) {
            frame = null
            sampledFrame = false
        }
    }

    private fun finishFrame() {
        val completed = frame ?: return
        if (outstanding == null && sampledFrame) {
            admission.frameObserved(completed.lease)
            frame = null
            sampledFrame = false
        }
    }
}
