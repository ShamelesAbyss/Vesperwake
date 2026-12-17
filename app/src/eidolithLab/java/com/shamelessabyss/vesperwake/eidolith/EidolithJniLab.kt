// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import java.nio.ByteBuffer

/**
 * Direct-buffer host/frame experiment, registered only in the opted-in debug lab.
 * The Canvas renderer and world/save systems do not depend on this bridge.
 */
object EidolithJniLab {
    const val MAX_INPUT_BYTES = 32_784
    const val MAX_OUTPUT_BYTES = 49_186
    const val BAD_BUFFER = -1
    const val BAD_PACKET = -2
    const val OUTPUT_TOO_SMALL = -3
    const val INTERNAL_ERROR = -4
    const val NATIVE_UNAVAILABLE = -10

    private val available: Boolean by lazy {
        try {
            System.loadLibrary("vesper_eidolith_lab")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * Make one synchronous JNI call over both buffers' current position/limit.
     * Success writes a positive byte count starting at output.position().
     * Neither position, limit nor byte order is modified. No caller buffer is
     * retained, and overlapping input/output windows are rejected by the ABI.
     * Do not change these buffer views/backing bytes during the call.
     */
    fun prepare(input: ByteBuffer, output: ByteBuffer): Int {
        if (!input.isDirect || !output.isDirect || output.isReadOnly) return BAD_BUFFER
        val bytes = input.remaining()
        if (bytes !in 16..MAX_INPUT_BYTES) return BAD_PACKET
        if (!available) return NATIVE_UNAVAILABLE
        return try {
            nativeFrame(input, input.position(), bytes, output, output.position(), output.remaining())
        } catch (_: UnsatisfiedLinkError) {
            NATIVE_UNAVAILABLE
        }
    }

    @JvmStatic
    private external fun nativeFrame(
        input: ByteBuffer,
        inputOffset: Int,
        inputBytes: Int,
        output: ByteBuffer,
        outputOffset: Int,
        outputBytes: Int,
    ): Int
}
