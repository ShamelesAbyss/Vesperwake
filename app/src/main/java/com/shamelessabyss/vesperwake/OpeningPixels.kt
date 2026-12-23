// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.nio.ByteBuffer

/** Cold launches prioritize entry. A deliberate replay can give the device
 * extra time to initialize the codec. Only an actual movie frame ends the wait. */
internal enum class OpeningLimits(val retryMs: Long, val deadlineMs: Long, val firstBufferMs: Long) {
    // On a busy cold boot the first MediaPlayer preparation can take
    // over 1.6 s. Leave room for a surface latch and a full decoder retry.
    STARTUP(3_500, 9_000, 3_500),
    REPLAY(3_500, 12_000, 4_000);

    fun stalled(displayed: Boolean, sinceOutputMs: Long) =
        sinceOutputMs >= if (displayed) 4_000L else firstBufferMs
}

/** The only master is 1920 x 1080. Sample the center of each 3 x 3 block.
 * The recovery path owns a single 900 KiB ARGB scratch and three scanlines. */
internal class OpeningPixels {
    companion object {
        const val WIDTH = 640
        const val HEIGHT = 360
    }

    class Plane(val bytes: ByteBuffer, val row: Int, val stride: Int) {
        private val base = bytes.position()
        fun read(y: Int, x: Int, count: Int, target: ByteArray) {
            require(stride in 1..4 && row >= (x + count - 1) * stride + 1)
            val offset = base.toLong() + y.toLong() * row + x * stride
            val length = (count - 1) * stride + 1
            require(offset >= 0 && offset + length <= bytes.limit())
            bytes.position(offset.toInt())
            bytes.get(target, 0, length)
        }
    }

    val argb = IntArray(WIDTH * HEIGHT)
    private val yLine = ByteArray(1920 * 4)
    private val uLine = ByteArray(960 * 4)
    private val vLine = ByteArray(960 * 4)

    // Limited range BT.601 or BT.709, fixed-point, independent of UV layout.
    fun convert(y: Plane, u: Plane, v: Plane, left: Int, top: Int, hd: Boolean) {
        require(left in 0..1920 && top in 0..1080 && left % 2 == 0 && top % 2 == 0)
        val rv = if (hd) 459 else 409
        val gu = if (hd) 55 else 100
        val gv = if (hd) 136 else 208
        val bu = if (hd) 541 else 516
        var i = 0
        for (row in 0 until HEIGHT) {
            val line = top + row * 3 + 1
            y.read(line, left, 1920, yLine)
            u.read(line / 2, left / 2, 960, uLine)
            v.read(line / 2, left / 2, 960, vLine)
            for (col in 0 until WIDTH) {
                val x = col * 3 + 1
                val luma = ((yLine[x * y.stride].toInt() and 255) - 16) * 298 + 128
                val cb = (uLine[(x / 2) * u.stride].toInt() and 255) - 128
                val cr = (vLine[(x / 2) * v.stride].toInt() and 255) - 128
                val red = ((luma + rv * cr) shr 8).coerceIn(0,255)
                val green = ((luma - gu * cb - gv * cr) shr 8).coerceIn(0,255)
                val blue = ((luma + bu * cb) shr 8).coerceIn(0,255)
                argb[i++] = -0x1000000 or (red shl 16) or (green shl 8) or blue
            }
        }
    }
}

/** Preserve master presentation timestamps through B frames and keyframe seeks. */
internal class OpeningClock(private val startUs: Long) {
    private var firstMs = -1L
    private var previousUs = -1L
    fun delay(ptsUs: Long, nowMs: Long): Long? {
        if (ptsUs < startUs - 39_999L || ptsUs <= previousUs) return null
        if (firstMs < 0) firstMs = nowMs
        previousUs = ptsUs
        return (ptsUs - startUs).coerceAtLeast(0) / 1000L - (nowMs - firstMs)
    }
}
