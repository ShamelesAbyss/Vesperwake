// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/**
 * Debug-only recorder for an already instrumented no-readback path. The caller
 * supplies actual elapsed-realtime timestamps; this class never imputes events
 * from order, verification transactions, or TextureView callbacks. Keep at most
 * one unambiguously identified frame per callback when the surface has no IDs.
 */
internal class EidolithPacingCapture(
    private val reference: String,
    private val candidate: String,
    private val context: Context,
    private val warmup: Int,
    private val samples: Int,
    private val budgetNs: Long,
    scheduleOffsetsNs: LongArray,
) {
    enum class Stage(val key: String) {
        START("start_ns"),
        PREPARED("prepared_ns"),
        SUBMITTED("submitted_ns"),
        GPU_FENCE_OBSERVED("gpu_fence_ns"),
        TEXTURE_CONSUMED("consumer_ns"),
        FRAME_TIMELINE_PRESENTED("present_ns"),
    }

    data class Context(
        val buildSha256: String,
        val routeSha256: String,
        val materialSha256: String,
        val deviceProfile: String,
        val driver: String,
        val surface: String,
        val thermalStatus: String,
        val width: Int,
        val height: Int,
        val refreshMillihz: Int,
        val hasCorrelatedFrameTimeline: Boolean = false,
    ) {
        init {
            require(listOf(buildSha256, routeSha256, materialSha256).all { SHA256.matches(it) })
            require(listOf(deviceProfile, driver, surface, thermalStatus).all { LABEL.matches(it) })
            require(width in 1..8192 && height in 1..8192 && refreshMillihz in 1000..500_000)
        }
    }

    private val offsets = scheduleOffsetsNs.copyOf()
    private val runs = mutableListOf<Run>()

    init {
        require(reference != candidate && LABEL.matches(reference) && LABEL.matches(candidate))
        require(warmup in 1..600 && samples in 5..3000 && offsets.size == warmup + samples)
        require(budgetNs in 1_000_000L..1_000_000_000L)
        require(offsets.indices.all { i ->
            offsets[i] in 0 until MAX_RUN_NS && (i == 0 || offsets[i] > offsets[i - 1])
        })
    }

    /**
     * Runs naturally alternate reference/candidate, then candidate/reference.
     * These modes are deliberately not defaults: proof/readback paths cannot
     * open a timing run. Callers must make their build/mode explicit.
     */
    @Synchronized
    fun openRun(variant: String, beginNs: Long, steadyState: Boolean, readback: Boolean): Run {
        check(steadyState && !readback) { "Do not time a correctness/readback run" }
        check(runs.size < 20)
        check(beginNs >= 0 && beginNs <= Long.MAX_VALUE - MAX_RUN_NS)
        runs.lastOrNull()?.let { check(beginNs > it.completedEnd()) { "Run overlaps prior capture" } }
        val expected = if (runs.size % 4 == 0 || runs.size % 4 == 3) reference else candidate
        check(variant == expected) { "Run not in AB/BA order" }
        return Run(variant, beginNs).also { runs.add(it) }
    }

    @Synchronized
    fun toJson(): String {
        check(runs.size >= 4 && runs.size % 4 == 0) { "Capture requires full ABBA blocks" }
        val json = StringBuilder()
        json.append("""{"schema":"eidolith-pacing-1","clock":"android-elapsed-realtime-ns","reference":""")
        json.quoted(reference).append(""","candidate":""").quoted(candidate)
        json.append(""","warmup":$warmup,"samples":$samples,"budget_ns":"$budgetNs","runs":[""")
        runs.forEachIndexed { index, run ->
            if (index != 0) json.append(',')
            run.writeTo(json)
        }
        return json.append("]}").toString()
    }

    internal inner class Run(private val variant: String, private val beginNs: Long) {
        private val data = LongArray(offsets.size * Stage.entries.size) { MISSING }
        private var endNs = MISSING

        fun scheduledAt(slot: Int): Long = beginNs + offsets[slot]

        /** Capture timestamp at source before dispatching it here. Reject duplicates. */
        @Synchronized
        fun record(slot: Int, stage: Stage, timestampNs: Long) {
            check(endNs == MISSING) { "Capture generation is closed" }
            require(slot in offsets.indices)
            require(timestampNs in scheduledAt(slot)..(beginNs + MAX_RUN_NS))
            check(stage != Stage.FRAME_TIMELINE_PRESENTED || context.hasCorrelatedFrameTimeline) {
                "No correlated FrameTimeline in this capture"
            }
            val index = slot * Stage.entries.size + stage.ordinal
            check(data[index] == MISSING) { "Duplicate event for slot" }
            data[index] = timestampNs
        }

        /**
         * The caller must stop scheduling, drain accepted work, and retire the
         * surface callbacks before closing. Late calls fail rather than being
         * mistaken for observations by a later run.
         */
        @Synchronized
        fun finish(end: Long) {
            check(endNs == MISSING)
            check(end > beginNs && end >= scheduledAt(offsets.lastIndex) && end <= beginNs + MAX_RUN_NS)
            for (slot in offsets.indices) {
                val at = slot * Stage.entries.size
                fun chain(earlier: Stage, later: Stage) {
                    val a = data[at + earlier.ordinal]
                    val b = data[at + later.ordinal]
                    check(b == MISSING || (a != MISSING && a <= b)) { "Invalid stages for slot $slot" }
                }
                for (stage in Stage.entries) check(data[at + stage.ordinal] <= end)
                chain(Stage.START, Stage.PREPARED)
                chain(Stage.PREPARED, Stage.SUBMITTED)
                chain(Stage.SUBMITTED, Stage.GPU_FENCE_OBSERVED)
                chain(Stage.SUBMITTED, Stage.TEXTURE_CONSUMED)
                chain(Stage.SUBMITTED, Stage.FRAME_TIMELINE_PRESENTED)
            }
            endNs = end
        }

        @Synchronized
        internal fun completedEnd(): Long {
            check(endNs != MISSING) { "Run not closed" }
            return endNs
        }

        @Synchronized
        internal fun writeTo(out: StringBuilder) {
            out.append("""{"variant":""").quoted(variant)
                .append(""","begin_ns":"$beginNs","end_ns":"${completedEnd()}","mode":"steady-state","readback":false,"context":{""")
                .append(""""build_sha256":""").quoted(context.buildSha256)
                .append(""","route_sha256":""").quoted(context.routeSha256)
                .append(""","material_sha256":""").quoted(context.materialSha256)
                .append(""","device_profile":""").quoted(context.deviceProfile)
                .append(""","driver":""").quoted(context.driver)
                .append(""","surface":""").quoted(context.surface)
                .append(""","thermal_status":""").quoted(context.thermalStatus)
                .append(""","width":${context.width},"height":${context.height},"refresh_millihz":${context.refreshMillihz}""")
                .append(""","presentation_source":""")
                .quoted(if (context.hasCorrelatedFrameTimeline) "android-frame-timeline" else "none")
                .append("""},"frames":[""")
            for (slot in offsets.indices) {
                if (slot != 0) out.append(',')
                out.append("""{"id":$slot,"scheduled_ns":"${scheduledAt(slot)}"""").append(',')
                for ((stageId, stage) in Stage.entries.withIndex()) {
                    if (stageId != 0) out.append(',')
                    out.quoted(stage.key).append(':')
                    val value = data[slot * Stage.entries.size + stageId]
                    if (value == MISSING) out.append("null") else out.append('"').append(value).append('"')
                }
                out.append('}')
                check(out.length < MAX_JSON_BYTES - 4) { "Pacing trace exceeds the analyzer size limit" }
            }
            out.append("]}")
        }
    }

    private companion object {
        const val MAX_RUN_NS = 600_000_000_000L
        const val MAX_JSON_BYTES = 16 * 1024 * 1024
        const val MISSING = -1L
        val SHA256 = Regex("[0-9a-f]{64}")
        val LABEL = Regex("[A-Za-z0-9_ +.:@/()-]{1,96}")
        fun StringBuilder.quoted(value: String): StringBuilder = append('"').append(value).append('"')
    }
}
