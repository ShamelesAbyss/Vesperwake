// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import com.shamelessabyss.vesperwake.eidolith.EidolithSurfaceProbeFlow.Step.*

fun main() {
    val generation = 14L
    val ids = listOf(21L,22L)
    val backdrop = EidolithSurfaceFixture.expectedScreen(null)
    val first = EidolithSurfaceFixture.expectedScreen(0)
    val second = EidolithSurfaceFixture.expectedScreen(1)
    check(first.contentEquals(second).not() && !first.contentEquals(backdrop))
    // Independently chosen metrology pixels in the first row, not derived from expectedScreen.
    check(first[0] == 0xffe0285a.toInt()) // opaque
    check(first[4] == 0xff1c7648.toInt()) // half alpha
    check(first[8] == EidolithSurfaceFixture.BACKDROP) // transparent
    fun gpu(index: Int) = EidolithSurfaceProbeFlow.Producer(generation,ids[index],index,true,true,
        EidolithSurfaceFixture.rgba(index))
    val composed = EidolithSurfaceProbeFlow(generation,ids,true)
    run {
        check(composed.screenshot(generation,BACKDROP,backdrop) && composed.gpu(gpu(0)))
        check(composed.screenshot(generation,SCREEN_A,first) && composed.gpu(gpu(1)))
        check(composed.screenshot(generation,SCREEN_B,second))
        check(composed.previouslyPresentedSlotReacquired(ids[0]) && composed.ownerClosed())
        check(composed.screenshot(generation,SCREEN_CLEAR,backdrop) && composed.step == PASSED)
    }
    val raw = EidolithSurfaceProbeFlow(generation,ids,false)
    check(raw.gpu(gpu(0)) && raw.gpu(gpu(1)))
    check(raw.previouslyPresentedSlotReacquired(ids[0]) && raw.ownerClosed() &&
        raw.step == EidolithSurfaceProbeFlow.Step.PASSED)

    val stale = EidolithSurfaceProbeFlow(generation,ids,true)
    check(stale.screenshot(generation,EidolithSurfaceProbeFlow.Step.BACKDROP,backdrop) && stale.gpu(gpu(0)))
    check(!stale.screenshot(generation-1,EidolithSurfaceProbeFlow.Step.SCREEN_A,first))
    check(stale.reason == "screen_receipt_stale")

    val badPixel = EidolithSurfaceProbeFlow(generation,ids,true)
    check(badPixel.screenshot(generation,EidolithSurfaceProbeFlow.Step.BACKDROP,backdrop) && badPixel.gpu(gpu(0)))
    check(!badPixel.screenshot(generation,EidolithSurfaceProbeFlow.Step.SCREEN_A,second))
    check(badPixel.reason == "composed_pixels_mismatch")

    val producer = EidolithSurfaceProbeFlow(generation,ids,false)
    check(!producer.gpu(gpu(0).copy(producerOwnershipReturned=false)) &&
        producer.reason == "producer_release_unproven")
    val rawMismatch = EidolithSurfaceProbeFlow(generation,ids,false)
    check(!rawMismatch.gpu(gpu(0).copy(premultipliedRgba=ByteArray(12))) &&
        rawMismatch.reason == "gpu_rgba_mismatch")

    val earlyClose = EidolithSurfaceProbeFlow(generation,ids,false)
    check(earlyClose.gpu(gpu(0)) && earlyClose.gpu(gpu(1)))
    check(!earlyClose.ownerClosed() && earlyClose.reason == "owner_closed_out_of_order")
    val wrongSlot = EidolithSurfaceProbeFlow(generation,ids,false)
    check(wrongSlot.gpu(gpu(0)) && wrongSlot.gpu(gpu(1)))
    check(!wrongSlot.previouslyPresentedSlotReacquired(ids[1]) && wrongSlot.reason == "retired_slot_identity_mismatch")
    println("EIDOLITH_MANAGED_SURFACE_PROBE_HOST_PASS: composed and raw scopes, independent alpha colors, stale/invalid/release negatives")
}
