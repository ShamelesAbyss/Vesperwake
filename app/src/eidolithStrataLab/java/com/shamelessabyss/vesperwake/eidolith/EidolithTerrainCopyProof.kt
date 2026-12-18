// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.hardware.HardwareBuffer
import android.os.Build
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun terrainCopyWitnessDescriptors() = IntArray(64) { slot ->
    when (slot) {
        0 -> 0
        7 -> 15
        8 -> 16
        63 -> 239
        else -> if (slot % 5 == 4) -1 else (slot * 97 + 31) % 240
    }
}

/** Readback exists only in the disposable Android qualification package. */
internal fun qualifyTerrainCopyWitness(buffer: HardwareBuffer, canonical: ByteBuffer, ids: IntArray): Int {
    if (Build.VERSION.SDK_INT < 29) error("Terrain hardware bitmap witness requires Android 10")
    val tile = EidolithTerrainTileBank.TILE
    val side = tile * 8
    val rowBytes = side * 4
    check(ids.size == 64 && ids.any { it == -1 } &&
        canonical.isDirect && canonical.isReadOnly && canonical.order() == ByteOrder.LITTLE_ENDIAN &&
        canonical.remaining() == EidolithTerrainTileBank.BYTE_COUNT)
    val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
    check(buffer.width == side && buffer.height == side && buffer.layers == 1 &&
        buffer.format == HardwareBuffer.RGBA_8888 && buffer.usage and usage == usage)
    val gpu = checkNotNull(Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB)))
    try {
        check(gpu.config == Bitmap.Config.HARDWARE && gpu.colorSpace?.isSrgb == true)
        val copied = checkNotNull(gpu.copy(Bitmap.Config.ARGB_8888, false))
        try {
            val count = rowBytes * side
            check(copied.rowBytes == rowBytes && copied.byteCount == count &&
                copied.isPremultiplied && copied.colorSpace?.isSrgb == true)
            // Preserve the storage bytes: getPixels() returns unpremultiplied colors.
            val bytes = ByteBuffer.allocate(count)
            copied.copyPixelsToBuffer(bytes)
            check(bytes.position() == count)
            for (y in 0 until side) for (x in 0 until side) {
                val slot = y / tile * 8 + x / tile
                val id = ids[slot]
                val sourceX = id % EidolithTerrainTileBank.COLUMNS * tile + x % tile
                val sourceY = id / EidolithTerrainTileBank.COLUMNS * tile + y % tile
                val sourceAt = sourceY * EidolithTerrainTileBank.ROW_BYTES + sourceX * 4
                val destAt = y * rowBytes + x * 4
                for (channel in 0..3) {
                    val expected = if (id == -1) 0.toByte() else canonical[sourceAt + channel]
                    check(bytes[destAt + channel] == expected) {
                        "Terrain copy differs at slot $slot descriptor $id: pixel ($x,$y) component $channel"
                    }
                }
            }
            return count
        } finally { copied.recycle() }
    } finally { gpu.recycle() }
}
