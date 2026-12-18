// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorSpace
import android.hardware.HardwareBuffer
import android.os.Build

/** Android instrumentation only. The supplied published buffer remains caller-owned. */
internal fun qualifyAhbPixelWitness(buffer: HardwareBuffer): Int {
    if (Build.VERSION.SDK_INT < 29) error("Hardware bitmap witness requires Android 10")
    val width = buffer.width
    val height = buffer.height
    check(width in 2..256 && height in 2..256 && buffer.layers == 1)
    check(buffer.format == HardwareBuffer.RGBA_8888)
    val needs = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
    check(buffer.usage and needs == needs)
    val wrapped = checkNotNull(Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB)))
    try {
        check(wrapped.config == Bitmap.Config.HARDWARE && wrapped.width == width && wrapped.height == height)
        // Deliberate probe-only GPU readback. Never call from app rendering.
        val readable = checkNotNull(wrapped.copy(Bitmap.Config.ARGB_8888, false))
        try {
            val pixels = IntArray(width * height)
            readable.getPixels(pixels, 0, width, 0, 0, width, height)
            for (y in 0 until height) for (x in 0 until width) {
                val expected = if (y < height / 2) {
                    if (x < width / 2) Color.TRANSPARENT else Color.RED
                } else {
                    if (x < width / 2) Color.GREEN else Color.BLUE
                }
                check(pixels[y * width + x] == expected) { "Unexpected hardware-buffer quadrant at ${x},${y}" }
            }
            return pixels.size
        } finally {
            readable.recycle()
        }
    } finally {
        wrapped.recycle()
    }
}
