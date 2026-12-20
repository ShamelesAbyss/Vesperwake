// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.os.SystemClock

/**
 * Host lifecycle owner for the native EIDOLITH unified runtime + AAudio RESONANCE output.
 * Construct, step, pause/resume, and close on the Android main/simulation thread only.
 * Gracefully degrades to no-op if native library is unavailable (e.g. non-ARM64 host test).
 */
internal class EidolithNativeRuntime : AutoCloseable {
    private var handle: Long = 0L
    val isActive: Boolean get() = handle != 0L

    fun start(
        seed: Long = 0xE1D0_1174L,
        worldPreset: Int = 2, // Medium
        displayHz: Int = 120,
        sampleRateHz: Int = 48_000,
    ): Boolean {
        if (handle != 0L || !nativeLoaded) return handle != 0L
        handle = runCatching { nativeCreate(seed, worldPreset, displayHz, sampleRateHz) }.getOrDefault(0L)
        return handle != 0L
    }

    fun step(
        displayHz: Int,
        thermalSeverity: Int = 0,
        audioFocus: Int = 0,
        moveX: Float = 0f,
        moveY: Float = 0f,
        jumpPressed: Boolean = false,
        jumpHeld: Boolean = false,
        foldTransition: Boolean = false,
    ): Boolean {
        val h = handle
        if (h == 0L) return false
        val tsUs = SystemClock.elapsedRealtimeNanos() / 1_000L
        return nativeStep(h, tsUs, displayHz, thermalSeverity, audioFocus, moveX, moveY, jumpPressed, jumpHeld, foldTransition)
    }

    fun setPaused(paused: Boolean) {
        val h = handle
        if (h != 0L) nativeSetPaused(h, paused)
    }

    fun exportSentinelJson(): String {
        val h = handle
        return if (h != 0L) nativeExportSentinelJson(h) else "{}"
    }

    override fun close() {
        val h = handle
        handle = 0L
        if (h != 0L) nativeDestroy(h)
    }

    companion object {
        private val nativeLoaded: Boolean = try {
            System.loadLibrary("vesper_eidolith")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }

        @JvmStatic private external fun nativeCreate(seed: Long, worldPreset: Int, displayHz: Int, sampleRateHz: Int): Long
        @JvmStatic private external fun nativeStep(
            handle: Long,
            timestampUs: Long,
            displayHz: Int,
            thermalSeverity: Int,
            audioFocus: Int,
            moveX: Float,
            moveY: Float,
            jumpPressed: Boolean,
            jumpHeld: Boolean,
            foldTransition: Boolean,
        ): Boolean
        @JvmStatic private external fun nativeSetPaused(handle: Long, paused: Boolean)
        @JvmStatic private external fun nativeExportSentinelJson(handle: Long): String
        @JvmStatic private external fun nativeDestroy(handle: Long)
    }
}
