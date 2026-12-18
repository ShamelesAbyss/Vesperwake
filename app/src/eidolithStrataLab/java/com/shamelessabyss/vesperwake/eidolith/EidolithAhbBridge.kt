// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.hardware.HardwareBuffer
import android.view.Surface
import java.nio.ByteBuffer

/** Loaded only by the explicitly enabled Strata witness instrumentation. */
internal object EidolithAhbBridge {
    init { System.loadLibrary("vesper_wsi") }
    @JvmStatic external fun nativeExportTerrainOpen(surface: Surface): Int
    @JvmStatic external fun nativeExportTerrainPoll(): Int
    @JvmStatic external fun nativeExportTerrainTake(): android.hardware.HardwareBuffer?
    @JvmStatic external fun nativeExportTerrainStats(reused: Int): Boolean
    @JvmStatic external fun nativeBeginExportSmoke(surface: Surface): Int
    @JvmStatic external fun nativeBegin(surface: Surface): Int
    @JvmStatic external fun nativeBeginTerrain(surface: Surface, pixels: ByteBuffer, descriptors: IntArray): Int
    @JvmStatic external fun nativePoll(): Int
    @JvmStatic external fun nativeTake(): HardwareBuffer?
    @JvmStatic external fun nativeEnd(): Boolean
    @JvmStatic external fun nativeBenchOpen(surface: Surface): Int
    @JvmStatic external fun nativeBenchDescribe(): String?
    @JvmStatic external fun nativeBenchSubmit(pixels: ByteBuffer?, descriptors: IntArray): Int
    @JvmStatic external fun nativeBenchPoll(elapsedNanos: LongArray): Int
    @JvmStatic external fun nativeBenchClose(quarantine: Boolean): Int
}
