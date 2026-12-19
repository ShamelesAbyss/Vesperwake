// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import java.util.concurrent.atomic.AtomicBoolean

/** FIFO worker-only policy, without an Android or compositor dependency. */
internal class EidolithReleaseFenceLedger(
    private val generation: Long,
    private val timeoutMs: Long,
    private val nowMs: () -> Long,
) {
    class Lease internal constructor(val generation: Long, val serial: Long, val slot: Int) {
        // Only the OS callback may set this; policy remains worker-confined.
        val callbackDelivered = AtomicBoolean(false)
    }
    enum class Failure {
        CALLBACK_MISSING, CALLBACK_PROCESSING_LATE, CALLBACK_IDENTITY_MISMATCH,
        CALLBACK_INVALID_OR_EMPTY_FENCE, FENCE_AWAIT_TIMEOUT_OR_ERROR,
        PRODUCER_UNCERTAIN, SUBMIT_INDETERMINATE, CLEAR_INDETERMINATE, CALLBACK_WORKER_STOPPED, WATCHDOG_WORKER_STOPPED,
    }
    private enum class State { FREE, WRITING, CURRENT, RETIRING }
    private class Slot(var state: State = State.FREE, var lease: Lease? = null, var deadline: Long = 0)
    private val owner = Thread.currentThread()
    private val slots = Array(2) { Slot() }
    private var serial = 0L
    private var closing = false
    var failure: Failure? = null
        private set
    val quarantined get() = failure != null

    init { require(generation > 0 && timeoutMs in 20L..2000L) }

    fun take(): Lease? {
        checkOwner()
        expire()
        if (closing || quarantined || serial == Long.MAX_VALUE) return null
        val index = slots.indexOfFirst { it.state == State.FREE }
        if (index < 0) return null
        val lease = Lease(generation, ++serial, index)
        slots[index].apply { state = State.WRITING; this.lease = lease }
        return lease
    }

    /** Same-thread exact lease. Call before platform apply, then quarantine if apply fails. */
    fun submitting(lease: Lease, producerComplete: Boolean): Boolean {
        checkOwner()
        expire()
        if (!producerComplete || closing || quarantined || matching(lease)?.state != State.WRITING) return false
        displaceCurrent()
        slots[lease.slot].state = State.CURRENT
        return true
    }

    /** Only a producer that has completed its own access can relinquish an unpublished lease. */
    fun discardCompletedWrite(lease: Lease): Boolean {
        checkOwner()
        expire()
        if (quarantined || matching(lease)?.state != State.WRITING) return false
        reset(slots[lease.slot])
        return true
    }

    /** Clearing the layer is not release; it starts the deadline for the former current lease. */
    fun clearing(): Boolean {
        checkOwner()
        expire()
        if (quarantined) return false
        displaceCurrent()
        return true
    }

    fun beginClose() {
        checkOwner()
        closing = true
    }

    fun releasable(): Boolean {
        checkOwner()
        return closing && !quarantined && slots.all { it.state == State.FREE }
    }

    fun callback(lease: Lease, validFence: () -> Boolean, awaitFence: (Long) -> Boolean): Boolean {
        checkOwner()
        if (quarantined) return false
        val slot = matching(lease)
        if (slot?.state != State.RETIRING) return poison(Failure.CALLBACK_IDENTITY_MISMATCH)
        if (!runCatching(validFence).getOrDefault(false)) return poison(Failure.CALLBACK_INVALID_OR_EMPTY_FENCE)
        val remaining = slot.deadline - nowMs()
        if (remaining <= 0) return poison(Failure.CALLBACK_PROCESSING_LATE)
        val signalled = try { awaitFence(remaining) } catch (_: Exception) { false }
        if (!signalled || nowMs() >= slot.deadline) return poison(Failure.FENCE_AWAIT_TIMEOUT_OR_ERROR)
        reset(slot)
        return true
    }

    fun timeoutDelayMs(): Long? {
        checkOwner()
        expire()
        return slots.filter { !quarantined && it.state == State.RETIRING }
            .minOfOrNull { it.deadline - nowMs() }?.coerceAtLeast(1L)
    }

    fun poison(reason: Failure): Boolean {
        checkOwner()
        if (failure == null) failure = reason
        return false
    }

    private fun displaceCurrent() {
        slots.firstOrNull { it.state == State.CURRENT }?.apply {
            state = State.RETIRING
            val now = nowMs()
            deadline = now.coerceAtMost(Long.MAX_VALUE - timeoutMs) + timeoutMs
        }
    }

    private fun expire() {
        val overdue = slots.firstOrNull { it.state == State.RETIRING && nowMs() >= it.deadline } ?: return
        poison(if (overdue.lease?.callbackDelivered?.get() == true)
            Failure.CALLBACK_PROCESSING_LATE else Failure.CALLBACK_MISSING)
    }

    private fun matching(lease: Lease): Slot? =
        slots.getOrNull(lease.slot)?.takeIf { it.lease === lease && lease.generation == generation }
    private fun reset(slot: Slot) { slot.state = State.FREE; slot.lease = null; slot.deadline = 0 }
    private fun checkOwner() { check(Thread.currentThread() === owner) { "Wrong render worker" } }
}
