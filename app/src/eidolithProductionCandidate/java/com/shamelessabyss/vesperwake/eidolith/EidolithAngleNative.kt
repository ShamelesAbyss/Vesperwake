// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.view.Surface
import com.shamelessabyss.vesperwake.core.EidolithGameplayBackend

/** Candidate-only FFI. The caller owns the worker, current generation and verified retirement. */
internal object EidolithAngleNative {
    enum class Open { OPENED_NO_PRESENT, REJECTED, BLOCKED, QUARANTINED }
    enum class Submit { EGL_QUEUED_ONLY, REJECTED, BLOCKED }
    enum class Close { RETIRED, REJECTED, QUARANTINED }
    private val linked by lazy { try { System.loadLibrary("eidolith_angle"); true } catch (_: LinkageError) { false } }

    fun open(surface: Surface, generation: Long, artEpoch: Long, width: Int, height: Int,
             atlasPremultipliedRgba: ByteArray, directVulkanRetired: Boolean): Open {
        if (!directVulkanRetired || !surface.isValid) return Open.REJECTED
        if (!linked) return Open.BLOCKED
        return when(nativeOpen(surface,generation,artEpoch,width,height,atlasPremultipliedRgba,directVulkanRetired)) {
            0 -> Open.OPENED_NO_PRESENT
            -1 -> Open.REJECTED
            -3 -> Open.QUARANTINED
            else -> Open.BLOCKED
        }
    }

    fun submit(serial: Long,surfaceGeneration: Long,worldGeneration: Long,viewportRevision: Long,
               frameRevision: Long,artEpoch: Long,packet: ByteArray): Submit {
        if (!linked) return Submit.BLOCKED
        return when(nativeSubmit(serial,surfaceGeneration,worldGeneration,viewportRevision,frameRevision,artEpoch,packet)) {
            1 -> Submit.EGL_QUEUED_ONLY
            -1 -> Submit.REJECTED
            else -> Submit.BLOCKED
        }
    }

    fun close(generation: Long): Close {
        if (!linked) return Close.REJECTED
        return when(nativeClose(generation)) {
            0 -> Close.RETIRED
            -3 -> Close.QUARANTINED
            else -> Close.REJECTED
        }
    }

    @JvmStatic
    fun allowAngleDriver(renderer: String?, version: String?): Boolean =
        EidolithGameplayBackend.identifyAngle(renderer,version)==EidolithGameplayBackend.AngleDriver.GLES_ON_VULKAN

    @JvmStatic private external fun nativeOpen(surface: Surface,generation: Long,artEpoch: Long,width: Int,height: Int,
                                                atlas: ByteArray,directRetired: Boolean): Int
    @JvmStatic private external fun nativeSubmit(serial: Long,surface: Long,world: Long,viewport: Long,frame: Long,
                                                  art: Long,packet: ByteArray): Int
    @JvmStatic private external fun nativeClose(generation: Long): Int
}
