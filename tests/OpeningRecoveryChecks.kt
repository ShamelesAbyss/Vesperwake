// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.nio.ByteBuffer

/** Exercise presentation and color math without a decoder. No asset derivative. */
internal object OpeningRecoveryChecks {
    @JvmStatic fun main(args: Array<String>) {
        val cold = OpeningLimits.STARTUP
        check(cold.deadlineMs-cold.retryMs >= 2_300)
        check(cold.deadlineMs <= 3_250 && cold.retryMs + cold.firstBufferMs < cold.deadlineMs)
        check(!cold.stalled(false,1_199) && cold.stalled(false,1_200))
        check(!cold.stalled(true,3_999) && cold.stalled(true,4_000))
        val manual = OpeningLimits.REPLAY
        check(!manual.stalled(false,3_999) && manual.stalled(false,4_000))
        check(manual.deadlineMs == 12_000L && manual.retryMs == 3_500L)
        val clock = OpeningClock(0)
        check(clock.delay(0,1_000) == 0L)
        check(clock.delay(40_000,1_025) == 15L)
        check(clock.delay(40_000,1_040) == null)
        check(clock.delay(80_000,1_195) == -115L)
        check(clock.delay(120_000,1_205) == -85L)
        check(clock.delay(30_160_000,31_135) == 25L)
        val resume = OpeningClock(11_001_000)
        check(resume.delay(10_960_000,9_000)==null)
        check(resume.delay(11_000_000,9_001)==0L)
        check(resume.delay(11_040_000,9_010)==30L)
        check(resume.delay(11_000_000,9_011)==null)
        val pixels = OpeningPixels()
        val y = ByteArray(1952 * 1088)
        val u = ByteArray(976 * 544)
        val v = ByteArray(976 * 544)
        fun wrapped(bytes: ByteArray, row: Int, stride: Int = 1, offset: Int = 0) =
            OpeningPixels.Plane(ByteBuffer.wrap(bytes).apply { position(offset) }, row, stride)
        fun solid(a: Int, b: Int, c: Int, hd: Boolean, expected: Int) {
            y.fill(a.toByte())
            u.fill(b.toByte())
            v.fill(c.toByte())
            pixels.convert(wrapped(y,1952),wrapped(u,976),wrapped(v,976),2,2,hd)
            check(pixels.argb.size == 640*360 && pixels.argb.all { it == expected })
        }
        solid(16,128,128,true,0xff000000.toInt())
        solid(235,128,128,true,0xffffffff.toInt())
        solid(81,90,240,false,0xffff0000.toInt())
        solid(63,102,240,true,0xffff0100.toInt())
        val uv = ByteArray(1952*544) { if (it%2==0) 102 else 240.toByte() }
        pixels.convert(wrapped(y,1952),wrapped(uv,1952,2),wrapped(uv,1952,2,1),2,2,true)
        check(pixels.argb.all { it==0xffff0100.toInt() })
        y[1952+1] = 16
        y[1078*1952+1918] = 235.toByte()
        u.fill(128.toByte())
        v.fill(128.toByte())
        pixels.convert(wrapped(y,1952),wrapped(u,976),wrapped(v,976),0,0,true)
        check(pixels.argb.first()==0xff000000.toInt() && pixels.argb.last()==0xffffffff.toInt())
        check(runCatching {
            pixels.convert(wrapped(y,1952),wrapped(ByteArray(4),976),wrapped(v,976),0,0,true)
        }.isFailure)
        println("OPENING_RECOVERY_PASS seek, presentation timing, strided planar and interleaved YUV, crop and limits")
        if (args.firstOrNull() == "--yuv") {
            // Optional offline run against decoded master pixels, streamed without files.
            val planes = listOf(ByteArray(1920*1080),ByteArray(960*540),ByteArray(960*540))
            val input = java.io.DataInputStream(System.`in`.buffered())
            val observed = mutableSetOf<Int>()
            repeat(754) {
                planes.forEach(input::readFully)
                pixels.convert(wrapped(planes[0],1920),wrapped(planes[1],960),wrapped(planes[2],960),0,0,true)
                observed += pixels.argb.contentHashCode()
            }
            check(input.read() == -1 && observed.size > 600)
            println("OPENING_MASTER_PASS 754 frames, ${observed.size} distinct pixel buffers")
        }
    }
}
