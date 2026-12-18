// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * UI-thread-only admission for a future opt-in Vulkan viewport. Not wired into
 * gameplay. The owner must serialize native open, submit and close on its worker,
 * and acknowledge retirement only after the native session and its lease are gone.
 */
class EidolithViewportAdmission(
    optedIn: Boolean = false,
    qualifiedBackend: Boolean = false,
) {
    class Lease internal constructor(val surfaceGeneration: Long)
    enum class Failure { SURFACE_LOST, OUT_OF_DATE, OPEN_FAILED, DEVICE_LOST, SUBMIT_TIMEOUT }

    private val allowed = optedIn && qualifiedBackend
    private var newestGeneration = 0L
    private var hasSurface = false
    private var attempted = false
    private var current: Lease? = null
    private var retiring = false
    private var observed = false
    private var failures = 0
    var lockedToCanvas = false
        private set

    /** Keep Canvas until a current lease has produced an observed frame. */
    val requiresCanvas: Boolean
        get() = !allowed || lockedToCanvas || retiring || !observed

    /** Generations identify new surfaces or resize epochs and must strictly increase. */
    fun surfaceAvailable(generation: Long) {
        if (generation <= newestGeneration) return
        newestGeneration = generation
        hasSurface = true
        attempted = false
        retireCurrent()
    }

    /** Expected lifecycle detach, not a GPU failure. Never honors a stale callback. */
    fun surfaceDestroyed(generation: Long) {
        if (!hasSurface || generation != newestGeneration) return
        hasSurface = false
        retireCurrent()
    }

    /** At most one attempt per live surface generation, and no overlapping native leases. */
    fun tryOpen(): Lease? {
        if (!allowed || lockedToCanvas || !hasSurface || attempted || current != null) return null
        attempted = true
        return Lease(newestGeneration).also { current = it }
    }

    fun frameObserved(lease: Lease) {
        if (current === lease && !retiring) observed = true
    }

    /** Failure counts are cumulative for this view, even across successful sessions. */
    fun failed(lease: Lease, failure: Failure) {
        if (current !== lease || retiring) return
        failures++
        lockedToCanvas = failures >= 2 || failure == Failure.DEVICE_LOST || failure == Failure.SUBMIT_TIMEOUT
        retireCurrent()
    }

    /** Owner must stop submissions and schedule native teardown for this lease. */
    fun retirementRequired(): Lease? = if (retiring) current else null

    /** Call only after native teardown; a stale or duplicate acknowledgment is harmless. */
    fun retired(lease: Lease) {
        if (!retiring || current !== lease) return
        current = null
        retiring = false
    }

    private fun retireCurrent() {
        observed = false
        retiring = current != null
    }
}
