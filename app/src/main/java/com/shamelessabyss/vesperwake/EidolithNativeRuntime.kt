// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.os.SystemClock
import android.view.Surface

/**
 * Host lifecycle owner for the unified EIDOLITH native runtime:
 * LUMEN Direct Vulkan + STRATA/KINETIC/AEGIS/VELOCITY/SENTINEL + RESONANCE AAudio.
 * Construct, step, render, pause/resume, and close on the Android main/simulation thread only.
 */
internal class EidolithNativeRuntime : AutoCloseable {
    private var handle: Long = 0L
    val isActive: Boolean get() = handle != 0L
    val isAudioActive: Boolean
        get() {
            val h = handle
            return h != 0L && runCatching { nativeIsAudioActive(h) }.getOrDefault(false)
        }
    @Volatile var isVulkanActive: Boolean = false
        private set

    fun uploadTerrainAtlas(width: Int, height: Int, rgba: ByteArray): Boolean {
        val h = handle
        if (h == 0L || width <= 0 || height <= 0) return false
        return runCatching { nativeUploadTerrainAtlas(h, width, height, rgba) }.getOrDefault(false)
    }

    fun start(
        seed: Long = 0xE1D0_1174L,
        worldPreset: Int = 2,
        displayHz: Int = 120,
        sampleRateHz: Int = 48_000,
    ): Boolean {
        if (handle != 0L || !nativeLoaded) return handle != 0L
        handle = runCatching { nativeCreate(seed, worldPreset, displayHz, sampleRateHz) }.getOrDefault(0L)
        return handle != 0L
    }

    fun attachSurface(surface: Surface, width: Int, height: Int): Boolean {
        val h = handle
        if (h == 0L || width <= 0 || height <= 0) return false
        val ok = runCatching { nativeAttachSurface(h, surface, width, height) }.getOrDefault(false)
        isVulkanActive = ok
        return ok
    }

    fun resizeSurface(width: Int, height: Int): Boolean {
        val h = handle
        if (h == 0L || width <= 0 || height <= 0) return false
        val ok = runCatching { nativeResizeSurface(h, width, height) }.getOrDefault(false)
        isVulkanActive = ok
        return ok
    }

    fun detachSurface() {
        isVulkanActive = false
        val h = handle
        if (h != 0L) runCatching { nativeDetachSurface(h) }
    }

    fun renderVulkanFrame(
        cols: Int,
        rows: Int,
        terrainIds: ShortArray,
        lightLevels: ByteArray,
        originX: Float,
        originY: Float,
        tilePitchPx: Float,
        viewW: Int,
        viewH: Int,
        skyTopArgb: Int,
        skyHorizonArgb: Int,
        daylight: Float,
    ): Boolean {
        val h = handle
        if (h == 0L || !isVulkanActive) return false
        return runCatching {
            nativeRenderVulkanFrame(
                h, cols, rows, terrainIds, lightLevels,
                originX, originY, tilePitchPx, viewW, viewH,
                skyTopArgb, skyHorizonArgb, daylight,
            )
        }.getOrDefault(false)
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

    fun syncWorld(seed: Long, playerX: Long, playerY: Long, hp: Long, invCount: Long) {
        val h = handle
        if (h != 0L) nativeSyncWorld(h, seed, playerX, playerY, hp, invCount)
    }

    fun applyTileEdit(tileX: Long, tileY: Long, newMaterial: Int, playerX: Float, playerY: Float): Long {
        val h = handle
        return if (h != 0L) nativeApplyTileEdit(h, tileX, tileY, newMaterial, playerX, playerY) else -1L
    }

    fun playSound(soundId: Int, priority: Int = 5, gain: Float = 0.75f, dx: Float = 0f, dy: Float = 0f) {
        val h = handle
        if (h != 0L) nativePlaySound(h, soundId, priority, gain, dx, dy)
    }

    fun setPaused(paused: Boolean) {
        val h = handle
        if (h != 0L) nativeSetPaused(h, paused)
    }

    fun exportSentinelJson(): String {
        val h = handle
        return if (h != 0L) nativeExportSentinelJson(h) else "{}"
    }

    fun getBackendInfoJson(): String {
        val h = handle
        return if (h != 0L) nativeGetBackendInfoJson(h) else "{\"active_backend\":\"UNINITIALIZED\"}"
    }

    override fun close() {
        isVulkanActive = false
        val h = handle
        handle = 0L
        if (h != 0L) nativeDestroy(h)
    }

    companion object {
        const val SOUND_FOOTSTEP = 0
        const val SOUND_JUMP = 1
        const val SOUND_LANDING = 2
        const val SOUND_MINING_IMPACT = 3
        const val SOUND_CAVE_AMBIENCE = 4

        private val nativeLoaded: Boolean = try {
            System.loadLibrary("vesper_eidolith")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }

        @JvmStatic private external fun nativeCreate(seed: Long, worldPreset: Int, displayHz: Int, sampleRateHz: Int): Long
        @JvmStatic private external fun nativeStep(
            handle: Long, timestampUs: Long, displayHz: Int, thermalSeverity: Int, audioFocus: Int,
            moveX: Float, moveY: Float, jumpPressed: Boolean, jumpHeld: Boolean, foldTransition: Boolean,
        ): Boolean
        @JvmStatic private external fun nativeSetPaused(handle: Long, paused: Boolean)
        @JvmStatic private external fun nativeAttachSurface(handle: Long, surface: Surface, width: Int, height: Int): Boolean
        @JvmStatic private external fun nativeResizeSurface(handle: Long, width: Int, height: Int): Boolean
        @JvmStatic private external fun nativeDetachSurface(handle: Long)
        @JvmStatic private external fun nativeUploadTerrainAtlas(handle: Long, width: Int, height: Int, rgba: ByteArray): Boolean
        @JvmStatic private external fun nativeIsAudioActive(handle: Long): Boolean
        @JvmStatic private external fun nativeRenderVulkanFrame(
            handle: Long, cols: Int, rows: Int, terrainIds: ShortArray, lightLevels: ByteArray,
            originX: Float, originY: Float, tilePitchPx: Float, viewW: Int, viewH: Int,
            skyTopArgb: Int, skyHorizonArgb: Int, daylight: Float,
        ): Boolean
        @JvmStatic private external fun nativeSyncWorld(handle: Long, seed: Long, playerX: Long, playerY: Long, hp: Long, invCount: Long)
        @JvmStatic private external fun nativeApplyTileEdit(handle: Long, tileX: Long, tileY: Long, newMaterial: Int, playerX: Float, playerY: Float): Long
        @JvmStatic private external fun nativePlaySound(handle: Long, soundId: Int, priority: Int, gain: Float, dx: Float, dy: Float)
        @JvmStatic private external fun nativeExportSentinelJson(handle: Long): String
        @JvmStatic private external fun nativeGetBackendInfoJson(handle: Long): String
        @JvmStatic private external fun nativeDestroy(handle: Long)
    }
}
