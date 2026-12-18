// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Fixed, offline-copyable partial receipt. No runtime identifiers or free-text input. */
internal object EidolithTitleTrialReceipt {
    enum class SameTargetDraw(val value:String) {
        NOT_OBSERVED("not_observed"),
        WITNESSED("witnessed")
    }

    fun encode(draw:SameTargetDraw):String = buildString {
        append("schema=eidolith_title_trial_receipt_v1\n")
        append("trial=explicitly_started_in_memory\n")
        append("same_target_vulkan_draw=${draw.value}\n")
        append("full_gameplay_parity=not_measured\n")
        append("frame_pacing=not_measured\n")
        append("save_compatibility=not_measured\n")
    }

    // A strict allowlist, not a permissive parser: reject unknown keys/values,
    // newline variants, duplicates, appended identifying data, and stale versions.
    fun decodeExact(copy:String):SameTargetDraw? =
        SameTargetDraw.entries.singleOrNull { encode(it)==copy }
}
