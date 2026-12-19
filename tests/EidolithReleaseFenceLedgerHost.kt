// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

private fun ledger(generation: Long = 1, now: () -> Long = { 0 }) =
    EidolithReleaseFenceLedger(generation, 100, now)
private fun EidolithReleaseFenceLedger.reserve() = checkNotNull(take())

fun main() {
    // Fake render worker clock and callback driver.
    var clock = 0L
    val recurring = ledger(now = { clock })
    val a = recurring.reserve()
    check(!recurring.submitting(a, producerComplete = false) && recurring.timeoutDelayMs() == null)
    check(recurring.submitting(a, producerComplete = true))
    check(recurring.timeoutDelayMs() == null) // Current buffer is not expected to release.
    clock += 250
    val b = recurring.reserve()
    check(recurring.submitting(b, producerComplete = true) && recurring.take() == null)
    clock += 20
    check(recurring.callback(a, { true }) { left -> check(left == 80L); true })
    val c = recurring.reserve()
    check(c.slot == a.slot && c !== a && c.serial > b.serial)
    check(recurring.discardCompletedWrite(c) && recurring.clearing())
    recurring.beginClose()
    check(recurring.take() == null && !recurring.releasable())
    check(recurring.callback(b, { true }) { true } && recurring.releasable())
    check(recurring.take() == null)

    var missingClock = 0L
    val missing = ledger(now = { missingClock })
    val m = missing.reserve()
    check(missing.submitting(m, producerComplete = true) && missing.clearing())
    check(missing.timeoutDelayMs() == 100L)
    missingClock = 100
    check(missing.timeoutDelayMs() == null && missing.take() == null &&
        missing.failure == EidolithReleaseFenceLedger.Failure.CALLBACK_MISSING)

    var lateClock = 0L
    val late = ledger(now = { lateClock })
    val l = late.reserve()
    check(late.submitting(l, producerComplete = true) && late.clearing())
    lateClock = 90
    check(!late.callback(l, { true }) { check(it == 10L); lateClock = 101; true })
    check(late.take() == null && late.quarantined)

    val invalid = ledger()
    val i = invalid.reserve()
    check(invalid.submitting(i, producerComplete = true) && invalid.clearing())
    check(!invalid.callback(i, { false }) { error("empty fence should not be awaited") } &&
        invalid.failure == EidolithReleaseFenceLedger.Failure.CALLBACK_INVALID_OR_EMPTY_FENCE && invalid.take() == null)
    val timeout = ledger()
    val f = timeout.reserve()
    check(timeout.submitting(f, producerComplete = true) && timeout.clearing())
    check(!timeout.callback(f, { true }) { false } &&
        timeout.failure == EidolithReleaseFenceLedger.Failure.FENCE_AWAIT_TIMEOUT_OR_ERROR)
    var queuedNow = 0L
    val queued = ledger(now = { queuedNow })
    val q = queued.reserve()
    check(queued.submitting(q, producerComplete = true) && queued.clearing())
    q.callbackDelivered.set(true)
    queuedNow = 100L
    check(queued.timeoutDelayMs() == null &&
        queued.failure == EidolithReleaseFenceLedger.Failure.CALLBACK_PROCESSING_LATE)

    val wrong = ledger()
    val w = wrong.reserve()
    check(wrong.submitting(w, producerComplete = true) && wrong.clearing())
    val forged = EidolithReleaseFenceLedger.Lease(w.generation, w.serial, w.slot)
    check(!wrong.callback(forged, { true }) { error("must not wait on incorrect identity") } && wrong.quarantined)

    val early = ledger()
    val e = early.reserve()
    check(early.submitting(e, producerComplete = true))
    check(!early.callback(e, { true }) { error("not retired") } && early.quarantined)

    val dup = ledger()
    val d = dup.reserve()
    check(dup.submitting(d, producerComplete = true) && dup.clearing() && dup.callback(d, { true }) { true })
    check(!dup.callback(d, { true }) { error("already consumed") } && dup.quarantined)

    val thrown = ledger()
    val t = thrown.reserve()
    check(thrown.submitting(t, producerComplete = true) && thrown.clearing())
    check(!thrown.callback(t, { true }) { throw InterruptedException("fake platform await interruption") } && thrown.quarantined)

    val pausedProducer = ledger()
    val p = pausedProducer.reserve()
    pausedProducer.beginClose()
    check(!pausedProducer.submitting(p, producerComplete = true) && !pausedProducer.releasable())
    check(pausedProducer.discardCompletedWrite(p) && pausedProducer.releasable())

    val offThread = ledger()
    val rejected = java.util.concurrent.atomic.AtomicBoolean(false)
    Thread { rejected.set(runCatching { offThread.take() }.isFailure) }.apply { start(); join() }
    check(rejected.get())
    println("EIDOLITH_SURFACE_RELEASE_LEDGER_PASS: 12 scenarios; reuse only on matching timely release, no panel claim")
}
