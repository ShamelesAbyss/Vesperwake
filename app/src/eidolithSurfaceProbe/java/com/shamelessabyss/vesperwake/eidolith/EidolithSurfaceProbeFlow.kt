// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/** Pure fixed fixture and fail-closed evidence state, driven only by one render worker. */
internal object EidolithSurfaceFixture {
    const val WIDTH = 24
    const val HEIGHT = 12
    const val BACKDROP = 0xff182c40.toInt()
    const val TOLERANCE = 5

    /** Straight layout, premultiplied RGBA8: opaque, half alpha, transparent, repeating asymmetrically. */
    fun rgba(index: Int): ByteArray {
        require(index == 0 || index == 1)
        return ByteArray(WIDTH * HEIGHT * 4).also { bytes ->
            for (y in 0 until HEIGHT) for (x in 0 until WIDTH) {
                val color = when ((x / 4 + (y / 3) * 2 + index) % 3) {
                    0 -> if (index == 0) intArrayOf(224, 40, 90, 255) else intArrayOf(64, 218, 32, 255)
                    1 -> if (index == 0) intArrayOf(16, 96, 40, 128) else intArrayOf(96, 24, 72, 128)
                    else -> intArrayOf(0, 0, 0, 0)
                }
                color.forEachIndexed { c, value -> bytes[(y * WIDTH + x) * 4 + c] = value.toByte() }
            }
        }
    }
    fun expectedScreen(index: Int?): IntArray {
        if (index == null) return IntArray(WIDTH * HEIGHT) { BACKDROP }
        val bytes = rgba(index)
        return IntArray(WIDTH * HEIGHT) { i ->
            val offset = i * 4
            val a = bytes[offset+3].toInt() and 255
            fun blend(c: Int, shift: Int): Int =
                (bytes[offset+c].toInt() and 255) +
                    (((BACKDROP ushr shift and 255) * (255-a) + 127) / 255)
            0xff000000.toInt() or (blend(0,16) shl 16) or (blend(1,8) shl 8) or blend(2,0)
        }
    }
    fun matchesScreen(index: Int?, actual: IntArray): Boolean {
        val expected = expectedScreen(index)
        return expected.size == actual.size && actual.indices.all { i ->
            (actual[i] ushr 24) == 255 && listOf(16,8,0).all { bit ->
                kotlin.math.abs((actual[i] ushr bit and 255)-(expected[i] ushr bit and 255)) <= TOLERANCE
            }
        }
    }
}

internal class EidolithSurfaceProbeFlow(private val generation: Long, expectedIds: List<Long>, private val composed: Boolean) {
    enum class Step { BACKDROP, GPU_A, SCREEN_A, GPU_B, SCREEN_B, RETIRED_A, RETIRED_B, SCREEN_CLEAR, PASSED, FAILED }
    data class Producer(
        val generation: Long, val hardwareId: Long, val frame: Int,
        val gpuCompleted: Boolean, val producerOwnershipReturned: Boolean, val premultipliedRgba: ByteArray,
    )
    private val expectedIds = expectedIds.toList()
    var step = if (composed) Step.BACKDROP else Step.GPU_A
        private set
    var reason: String? = null
        private set
    init { require(generation > 0 && expectedIds.size == 2 && expectedIds[0] != 0L &&
        expectedIds[1] != 0L && expectedIds[0] != expectedIds[1]) }

    fun screenshot(generation: Long, claimedStep: Step, pixels: IntArray): Boolean {
        if (terminal()) return false
        if (generation != this.generation || claimedStep != step) return fail("screen_receipt_stale")
        val (fixture, next) = when (step) {
            Step.BACKDROP -> null to Step.GPU_A
            Step.SCREEN_A -> 0 to Step.GPU_B
            Step.SCREEN_B -> 1 to Step.RETIRED_A
            Step.SCREEN_CLEAR -> null to Step.PASSED
            else -> return fail("screen_receipt_out_of_order")
        }
        if (!EidolithSurfaceFixture.matchesScreen(fixture, pixels)) return fail("composed_pixels_mismatch")
        step = next
        return true
    }

    fun gpu(proof: Producer): Boolean {
        if (terminal()) return false
        val index = when (step) { Step.GPU_A -> 0; Step.GPU_B -> 1; else -> return fail("gpu_receipt_out_of_order") }
        if (proof.generation != generation || proof.frame != index || proof.hardwareId != expectedIds[index])
            return fail("gpu_receipt_wrong_identity")
        if (!proof.gpuCompleted || !proof.producerOwnershipReturned) return fail("producer_release_unproven")
        if (!proof.premultipliedRgba.contentEquals(EidolithSurfaceFixture.rgba(index)))
            return fail("gpu_rgba_mismatch")
        step = if (composed) {
            if (index == 0) Step.SCREEN_A else Step.SCREEN_B
        } else if (index == 0) Step.GPU_B else Step.RETIRED_A
        return true
    }

    fun previouslyPresentedSlotReacquired(id: Long): Boolean {
        if (terminal()) return false
        if (step != Step.RETIRED_A || id != expectedIds[0]) return fail("retired_slot_identity_mismatch")
        step = Step.RETIRED_B
        return true
    }

    fun ownerClosed(): Boolean {
        if (terminal()) return false
        if (step != Step.RETIRED_B) return fail("owner_closed_out_of_order")
        step = if (composed) Step.SCREEN_CLEAR else Step.PASSED
        return true
    }

    fun fail(message: String): Boolean {
        if (!terminal()) { step = Step.FAILED; reason = message }
        return false
    }
    private fun terminal() = step == Step.PASSED || step == Step.FAILED
}
