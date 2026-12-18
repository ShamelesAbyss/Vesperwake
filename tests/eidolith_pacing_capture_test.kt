// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

private fun rejected(block: () -> Any?) {
    check(runCatching(block).isFailure) { "Invalid capture succeeded" }
}

fun main() {
    val context = EidolithPacingCapture.Context("a".repeat(64), "b".repeat(64), "c".repeat(64),
        "emulator", "SwiftShader", "test TextureView", "nominal", 128, 128, 60_000)
    val schedule = LongArray(6) { 20_000_000L * it }
    val capture = EidolithPacingCapture("one-shot", "persistent", context, 1, 5, 16_666_667L, schedule)
    val epoch = 90_000_000_000_000_000L
    schedule[0] = 400 // caller may reuse input storage
    rejected { capture.openRun("one-shot", epoch, steadyState = true, readback = true) }
    rejected { capture.openRun("persistent", epoch, steadyState = true, readback = false) }
    listOf("one-shot", "persistent", "persistent", "one-shot").forEachIndexed { index, variant ->
        val begin = epoch + index * 1_000_000_000L
        val run = capture.openRun(variant, begin, steadyState = true, readback = false)
        check(run.scheduledAt(0) == begin)
        rejected { capture.openRun(variant, begin, steadyState = true, readback = false) }
        for (slot in 0..5) {
            val planned = run.scheduledAt(slot)
            // Delivery order can differ: event time at source determines chronology.
            run.record(slot, EidolithPacingCapture.Stage.PREPARED, planned + 1_000_000L)
            run.record(slot, EidolithPacingCapture.Stage.START, planned + 100_000L)
            run.record(slot, EidolithPacingCapture.Stage.SUBMITTED, planned + 2_000_000L)
            val delay = if (index == 0 && slot == 0) 30_000_000L else if (variant == "one-shot") 10_000_000L else 8_000_000L
            if (index != 0 || slot != 3) run.record(slot, EidolithPacingCapture.Stage.TEXTURE_CONSUMED, planned + delay)
            rejected { run.record(slot, EidolithPacingCapture.Stage.START, planned + 200_000L) }
            rejected { run.record(slot, EidolithPacingCapture.Stage.FRAME_TIMELINE_PRESENTED, planned + delay) }
        }
        rejected { run.finish(begin + 1) }
        run.finish(begin + 200_000_000L)
        rejected { run.record(0, EidolithPacingCapture.Stage.GPU_FENCE_OBSERVED, begin + 1) }
        if (index < 3) rejected { capture.toJson() }
    }
    print(capture.toJson())
}
