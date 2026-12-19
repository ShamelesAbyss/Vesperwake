// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.view.Surface
import java.nio.ByteBuffer
import com.shamelessabyss.vesperwake.core.EidolithGameplayBackend

/** Candidate-only FFI. The caller owns the worker, current generation and verified retirement. */
internal object EidolithAngleNative {
    enum class Open { OPENED_NO_PRESENT, REJECTED, BLOCKED, QUARANTINED }
    enum class Submit { EGL_QUEUED_ONLY, REJECTED, BLOCKED }
    enum class Close { RETIRED, REJECTED, QUARANTINED }
    enum class Failure(val code: Int) {
        MISSING_LIBRARY(-100), INVALID_REQUEST(-1), UNKNOWN_BLOCKED(-2), QUARANTINED(-3),
        EGL_DISPLAY(-10), EGL_CONFIG(-11), NATIVE_WINDOW(-12), WINDOW_GEOMETRY(-13),
        EGL_API(-14), EGL_CONTEXT(-15), EGL_SURFACE(-16), EGL_CURRENT(-17),
        EXTENT_QUERY(-18), EXTENT_MISMATCH(-19), DRIVER_NOT_PROVEN_ANGLE_VULKAN(-20), NOT_ES3(-21),
        SHADER_PROGRAM(-22), GL_ATLAS(-23), STALE_TICKET(-24), SCENE_PACKET(-25),
        GL_PRE_DRAW(-26), GL_DRAW(-27), EGL_SWAP(-28), POLICY_BRIDGE(-29), ALLOCATION(-30),
        EXPEDITION_COMPANION(-31), GLES_READBACK(-32), EXPEDITION_ATLAS_FORMAT(-33)
    }
    @Volatile var latestFailure: Failure? = null
        private set

    private fun record(code: Int) {
        val stage = if (code <= -1001) code+1000 else code
        latestFailure = if (code >= 0) null else
            Failure.entries.firstOrNull { it.code==stage } ?: Failure.UNKNOWN_BLOCKED
    }
    private val linked by lazy { try { System.loadLibrary("eidolith_angle"); true } catch (_: LinkageError) { false } }

    fun open(surface: Surface, generation: Long, artEpoch: Long, width: Int, height: Int,
             atlasPremultipliedRgba: ByteArray, directVulkanRetired: Boolean): Open {
        if (!directVulkanRetired || !surface.isValid) {
            latestFailure=Failure.INVALID_REQUEST
            return Open.REJECTED
        }
        if (!linked) {
            latestFailure=Failure.MISSING_LIBRARY
            return Open.BLOCKED
        }
        val code=nativeOpen(surface,generation,artEpoch,width,height,atlasPremultipliedRgba,directVulkanRetired)
        record(code)
        if (code <= -1001) return Open.QUARANTINED
        return when(code) {
            0 -> Open.OPENED_NO_PRESENT
            -1 -> Open.REJECTED
            -3 -> Open.QUARANTINED
            else -> Open.BLOCKED
        }
    }

    fun submit(serial: Long,surfaceGeneration: Long,worldGeneration: Long,viewportRevision: Long,
               frameRevision: Long,artEpoch: Long,packet: ByteArray): Submit {
        if (!linked) {
            latestFailure=Failure.MISSING_LIBRARY
            return Submit.BLOCKED
        }
        val code=nativeSubmit(serial,surfaceGeneration,worldGeneration,viewportRevision,frameRevision,artEpoch,packet)
        record(code)
        return when(code) {
            1 -> Submit.EGL_QUEUED_ONLY
            -1 -> Submit.REJECTED
            else -> Submit.BLOCKED
        }
    }

    fun openExpedition(surface: Surface,generation: Long,artEpoch: Long,width: Int,height: Int,
                       atlas: ByteBuffer,directVulkanRetired: Boolean): Open {
        if(!directVulkanRetired||!surface.isValid) {
            latestFailure=Failure.INVALID_REQUEST
            return Open.REJECTED
        }
        if(!atlas.isDirect||!atlas.isReadOnly||atlas.position()!=0||atlas.remaining()!=956416||atlas.capacity()!=956416) {
            latestFailure=Failure.EXPEDITION_ATLAS_FORMAT
            return Open.REJECTED
        }
        if(!linked) { latestFailure=Failure.MISSING_LIBRARY; return Open.BLOCKED }
        val code=try {
            nativeOpenExpedition(surface,generation,artEpoch,width,height,atlas,directVulkanRetired)
        } catch (_: LinkageError) { latestFailure=Failure.MISSING_LIBRARY; return Open.BLOCKED }
        record(code)
        return when {
            code <= -1001 -> Open.QUARANTINED
            code == 0 -> Open.OPENED_NO_PRESENT
            code == -1 -> Open.REJECTED
            else -> Open.BLOCKED
        }
    }

    fun submitExpedition(serial: Long,surfaceGeneration: Long,worldGeneration: Long,viewportRevision: Long,
                         frameRevision: Long,artEpoch: Long,packet: ByteArray,companion: ByteArray,proofRgba: ByteArray): Submit {
        if(!linked) { latestFailure=Failure.MISSING_LIBRARY; return Submit.BLOCKED }
        val code=try {
            nativeSubmitExpedition(serial,surfaceGeneration,worldGeneration,viewportRevision,frameRevision,artEpoch,
                packet,companion,proofRgba)
        } catch (_: LinkageError) { latestFailure=Failure.MISSING_LIBRARY; return Submit.BLOCKED }
        record(code)
        return when(code) {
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
    @JvmStatic private external fun nativeOpenExpedition(surface: Surface,generation: Long,art: Long,width: Int,
                                                         height: Int,atlas: ByteBuffer,directRetired: Boolean): Int
    @JvmStatic private external fun nativeSubmitExpedition(serial: Long,surface: Long,world: Long,viewport: Long,
                                                           frame: Long,art: Long,packet: ByteArray,
                                                           companion: ByteArray,proofRgba: ByteArray): Int
    @JvmStatic private external fun nativeClose(generation: Long): Int
}
