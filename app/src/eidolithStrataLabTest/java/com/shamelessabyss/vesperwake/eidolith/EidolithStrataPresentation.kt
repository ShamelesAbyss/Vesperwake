// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.view.Surface
import java.nio.ByteBuffer

/** Controlled WSI instrumentation only; never called by gameplay. */
internal object EidolithStrataPresentation {
    /**
     * Call on the isolated WSI worker with an owned test Surface and bundled
     * eidolith_strata.spv. Own the EDF1 bytes exclusively until return. The
     * caller flips/slices to the Rust-written prefix first. No input is retained,
     * and proof changes only on a successfully copied Vulkan RGBA8 readback.
     */
    fun present(surface: Surface, shader: ByteArray, proof: ByteArray,
                frame: ByteBuffer, left: Int, top: Int): String {
        if (!frame.isDirect) return "Unavailable: invalid EDF1 frame or crop"
        return try {
            System.loadLibrary("vesper_wsi")
            nativePresent(surface, shader, proof, frame, frame.position(), frame.remaining(), left, top)
        } catch (_: LinkageError) {
            "Unavailable: optional Vulkan preview library"
        }
    }

    fun openSession(surface: Surface, shader: ByteArray): String {
        return try {
            System.loadLibrary("vesper_wsi")
            nativeOpenSession(surface, shader)
        } catch (_: LinkageError) {
            "Unavailable: persistent Vulkan preview library"
        }
    }

    fun presentSession(proof: ByteArray, frame: ByteBuffer, left: Int, top: Int): String {
        if (!frame.isDirect) return "Unavailable: invalid EDF1 frame or crop"
        return nativePresentSession(proof, frame, frame.position(), frame.remaining(), left, top)
    }

    fun presentTiming(timestamps: LongArray, frame: ByteBuffer, left: Int, top: Int): String {
        if (!frame.isDirect) return "Unavailable: invalid EDF1 frame or crop"
        return nativePresentTiming(timestamps, frame, frame.position(), frame.remaining(), left, top)
    }

    /** Exact numeric tuple copied from the live session on this worker; no label fallback. */
    fun sessionIdentity(): String? = try {
        nativeSessionIdentity()
    } catch (_: LinkageError) {
        null
    }

    fun closeSession() = nativeCloseSession()

    @JvmStatic
    private external fun nativeSessionIdentity(): String?

    @JvmStatic
    private external fun nativePresentTiming(timestamps: LongArray, frame: ByteBuffer,
                                             offset: Int, length: Int, left: Int, top: Int): String

    @JvmStatic
    private external fun nativeOpenSession(surface: Surface, shader: ByteArray): String

    @JvmStatic
    private external fun nativePresentSession(proof: ByteArray, frame: ByteBuffer,
                                              offset: Int, length: Int, left: Int, top: Int): String

    @JvmStatic
    private external fun nativeCloseSession()

    @JvmStatic
    private external fun nativePresent(surface: Surface, shader: ByteArray,
                                       proof: ByteArray, frame: ByteBuffer,
                                       offset: Int, length: Int, left: Int, top: Int): String
}
