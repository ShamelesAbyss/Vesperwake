// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import com.shamelessabyss.vesperwake.core.EidolithViewportWorkerSequence.Command

fun main() {
    fun ready(): EidolithViewportWorkerSequence = EidolithViewportWorkerSequence(true, true).also {
        it.surfaceAvailable(1)
        it.opened(it.lifecycleCommand() as Command.Open)
    }

    val disabled = EidolithViewportWorkerSequence()
    disabled.surfaceAvailable(1)
    check(disabled.lifecycleCommand() == null && disabled.submit() == null && disabled.requiresCanvas)

    val seq = EidolithViewportWorkerSequence(true, true)
    seq.surfaceAvailable(1)
    val first = seq.lifecycleCommand() as Command.Open
    check(first.lease.surfaceGeneration == 1L && seq.requiresCanvas)
    check(seq.lifecycleCommand() == null && seq.submit() == null)
    seq.surfaceAvailable(2) // A resize during JNI open, followed by another before close.
    seq.surfaceAvailable(3)
    seq.surfaceDestroyed(2)
    check(seq.lifecycleCommand() == null && seq.requiresCanvas)
    seq.opened(first)
    val retired = seq.lifecycleCommand() as Command.Close
    check(retired.lease === first.lease && seq.lifecycleCommand() == null)
    seq.opened(first, EidolithViewportAdmission.Failure.DEVICE_LOST) // stale native callback
    check(!seq.lockedToCanvas)
    seq.closed(retired)

    val open = seq.lifecycleCommand() as Command.Open
    check(open.lease.surfaceGeneration == 3L)
    seq.opened(open)
    val a = checkNotNull(seq.submit())
    check(a.lease === open.lease && a.sequence == 1L)
    seq.frameObserved(a) // Consumer observed before JNI return.
    check(seq.requiresCanvas && seq.submit() == null)
    seq.submitted(a)
    check(!seq.requiresCanvas)
    val b = checkNotNull(seq.submit())
    check(b.sequence == 2L)
    seq.submitted(b) // JNI return alone cannot pair a texture.
    seq.frameObserved(a)
    check(seq.submit() == null)
    seq.frameObserved(b)
    val c = checkNotNull(seq.submit())
    seq.surfaceDestroyed(3) // Revoke immediately without waiting for a sampled frame.
    check(seq.requiresCanvas && seq.lifecycleCommand() == null && seq.submit() == null)
    seq.frameObserved(c)
    seq.submitted(c)
    val close = seq.lifecycleCommand() as Command.Close
    seq.surfaceAvailable(4)
    check(seq.lifecycleCommand() == null)
    seq.closed(close)

    val replacement = seq.lifecycleCommand() as Command.Open
    seq.opened(replacement)
    val current = checkNotNull(seq.submit())
    check(current.sequence == 1L && current.lease.surfaceGeneration == 4L)
    seq.closed(close)
    seq.frameObserved(a)
    seq.submitted(c, EidolithViewportAdmission.Failure.DEVICE_LOST)
    check(seq.requiresCanvas && !seq.lockedToCanvas)
    seq.submitted(current)
    seq.frameObserved(current)
    check(!seq.requiresCanvas)

    val timed = ready()
    val frame = checkNotNull(timed.submit())
    timed.frameTimedOut(frame)
    check(timed.requiresCanvas && timed.lockedToCanvas && timed.lifecycleCommand() == null)
    timed.frameObserved(frame)
    timed.submitted(frame)
    timed.closed(timed.lifecycleCommand() as Command.Close)
    timed.surfaceAvailable(2)
    check(timed.lifecycleCommand() == null && timed.submit() == null)

    val unsuccessful = EidolithViewportWorkerSequence(true, true)
    unsuccessful.surfaceAvailable(1)
    val bad = unsuccessful.lifecycleCommand() as Command.Open
    unsuccessful.opened(bad, EidolithViewportAdmission.Failure.OPEN_FAILED)
    check(unsuccessful.requiresCanvas)
    unsuccessful.closed(unsuccessful.lifecycleCommand() as Command.Close)
    check(unsuccessful.lifecycleCommand() == null) // One attempt per surface generation.
    unsuccessful.surfaceAvailable(2)
    val good = unsuccessful.lifecycleCommand() as Command.Open
    unsuccessful.opened(good)
    val lost = checkNotNull(unsuccessful.submit())
    unsuccessful.frameObserved(lost)
    unsuccessful.submitted(lost, EidolithViewportAdmission.Failure.SURFACE_LOST)
    check(unsuccessful.requiresCanvas && unsuccessful.lockedToCanvas)
    check(unsuccessful.lifecycleCommand() is Command.Close)
    println("EIDOLITH_VIEWPORT_WORKER_SEQUENCE_PASS: queued teardown, stale callbacks, paired frames and bounded fallback")
}
