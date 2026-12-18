// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    val flags = listOf(false to false, true to false, false to true)
    for ((optedIn, qualified) in flags) {
        val view = EidolithViewportAdmission(optedIn, qualified)
        view.surfaceAvailable(1)
        check(view.requiresCanvas && view.tryOpen() == null)
    }

    val view = EidolithViewportAdmission(optedIn = true, qualifiedBackend = true)
    check(view.tryOpen() == null)
    view.surfaceAvailable(0)
    check(view.tryOpen() == null)

    view.surfaceAvailable(1)
    val first = checkNotNull(view.tryOpen())
    check(first.surfaceGeneration == 1L && view.requiresCanvas)
    check(view.tryOpen() == null)
    view.frameObserved(first)
    check(!view.requiresCanvas)

    // A resize may arrive before the previous native lease has fully retired.
    view.surfaceAvailable(2)
    check(view.requiresCanvas && view.retirementRequired() === first && view.tryOpen() == null)
    view.surfaceDestroyed(1)
    view.frameObserved(first)
    view.failed(first, EidolithViewportAdmission.Failure.DEVICE_LOST)
    check(view.requiresCanvas && !view.lockedToCanvas)
    view.retired(first)
    val second = checkNotNull(view.tryOpen())
    check(second.surfaceGeneration == 2L && view.requiresCanvas)
    view.retired(first)
    view.frameObserved(second)
    check(!view.requiresCanvas)

    view.failed(second, EidolithViewportAdmission.Failure.SURFACE_LOST)
    check(view.requiresCanvas && !view.lockedToCanvas && view.retirementRequired() === second)
    view.failed(second, EidolithViewportAdmission.Failure.SURFACE_LOST)
    view.retired(second)
    view.surfaceAvailable(2) // Cannot reopen the same generation.
    check(view.tryOpen() == null)

    view.surfaceAvailable(3)
    val third = checkNotNull(view.tryOpen())
    view.frameObserved(third)
    check(!view.requiresCanvas)
    view.failed(third, EidolithViewportAdmission.Failure.OUT_OF_DATE)
    check(view.requiresCanvas && view.lockedToCanvas)
    view.retired(third)
    view.surfaceAvailable(4)
    check(view.tryOpen() == null)

    for (fatal in listOf(EidolithViewportAdmission.Failure.DEVICE_LOST, EidolithViewportAdmission.Failure.SUBMIT_TIMEOUT)) {
        val broken = EidolithViewportAdmission(true, true)
        broken.surfaceAvailable(1)
        val lease = checkNotNull(broken.tryOpen())
        broken.failed(lease, fatal)
        check(broken.lockedToCanvas && broken.requiresCanvas && broken.retirementRequired() === lease)
        broken.retired(lease)
        broken.surfaceAvailable(2)
        check(broken.tryOpen() == null)
    }

    val detached = EidolithViewportAdmission(true, true)
    detached.surfaceAvailable(Long.MAX_VALUE)
    val lease = checkNotNull(detached.tryOpen())
    detached.surfaceDestroyed(Long.MAX_VALUE)
    detached.retired(lease)
    detached.surfaceAvailable(Long.MIN_VALUE) // Wrapped and stale generations are rejected.
    check(detached.requiresCanvas && !detached.lockedToCanvas && detached.tryOpen() == null)
    println("EIDOLITH_VIEWPORT_ADMISSION_PASS: opt-in, qualification, stale callbacks, serialized retirement and bounded fallback")
}
