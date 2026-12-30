// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object BankwatchChecks {
    fun verify() {
        fun home(offset: Int, stage: Int) =
            Homestead(10, 6, 1, 1, IntArray(13) { 3 }, IntArray(13), offset, stage)
        val east = LumenQuadBatch(Bankwatch.LIMIT)
        val west = LumenQuadBatch(Bankwatch.LIMIT)
        fun draw(batch: LumenQuadBatch, house: Homestead?, tick: Long = 0L, motion: Boolean = true,
                 near: Boolean = false, cx: Double = 10.5, cy: Double = 6.0, offset: Double = 0.0) {
            batch.clear()
            val x = if (near && house != null) 10.5 + house.bankOffset + offset else 10.5
            Bankwatch.draw(batch, house, 256f, 96f, cx, cy, 32f, motion, x, 5.28, tick)
            check(batch.dropped == 0 && batch.criticalDrops == 0)
        }
        val present = home(2, 2)
        for (house in listOf(null, home(0, 0), home(-7, 1), home(1, 1), home(2, 3))) {
            draw(east, house)
            check(east.attempted == 0)
        }
        val tight = LumenQuadBatch(Bankwatch.LIMIT, 1)
        draw(tight, present)
        check(tight.attempted == 0)
        for (off in listOf(-16.0, 30.0, Double.NaN)) {
            draw(east, present, cx = off)
            check(east.attempted == 0)
            draw(east, present, cy = off)
            check(east.attempted == 0)
        }
        east.artReady = false
        draw(east, present)
        check(east.attempted == 0)
        east.artReady = true

        // Reading the signal must never require motion or a particular bank.
        for (near in listOf(false, true)) {
            val stills = mutableSetOf<Int>()
            for (stage in 0..2) {
                val right = home(6, stage)
                val left = home(-6, stage)
                val poses = mutableSetOf<Int>()
                var still: Int? = null
                for (motion in listOf(false, true)) for (t in 0L..239L step 4) {
                    draw(east, right, t, motion, near)
                    draw(west, left, t, motion, near)
                    check(east.count in 1..Bankwatch.LIMIT && west.count == east.count)
                    val a = east.floats
                    val b = west.floats
                    var key = 1
                    var top = 96f
                    for (j in 0 until east.count) {
                        val i = 16 * j
                        check(a[i] >= 432 && a[i] < a[i + 2] && a[i + 2] <= 464)
                        check(a[i + 1] >= 32 && a[i + 1] < a[i + 3] && a[i + 3] <= 96)
                        check(a[i] + b[i + 2] == 512f && a[i + 2] + b[i] == 512f)
                        check(a[i + 1] == b[i + 1] && a[i + 3] == b[i + 3])
                        check(east.flags[j] == LumenQuadBatch.TEX_SOLID && west.flags[j] == east.flags[j])
                        for (n in 8..15) check(a[i + n] == b[i + n])
                        top = minOf(top, a[i + 1])
                        for (n in 0..15) key = key * 31 + a[i + n].toRawBits()
                    }
                    check((top <= 36f) == (stage == 2))
                    if (near) {
                        val blink = motion && t in 193L..197L
                        checkFace(east, 1, stage, blink)
                        checkFace(west, -1, stage, blink)
                    }
                    if (motion) poses.add(key) else {
                        check(still == null || key == still)
                        still = key
                    }
                }
                check(poses.size >= 6)
                check(stills.add(checkNotNull(still)))
            }
        }

        // The post-catch Hero on Tiny 54 stopped at 46.33824, just inland
        // of the 46.5 anchor. Sweep every pixel of approach on either bank.
        for (stage in 0..2) for (side in listOf(-1, 1)) {
            val post = home(side * 6, stage)
            val center = 256 + side * 192
            for (n in -40..40) {
                val offset = if (n == -5) -.16176049286002 * side else n / 32.0
                draw(east, post, tick = 1011L, motion = false, near = true, offset = offset)
                val a = east.floats
                check(east.count in 1..Bankwatch.LIMIT)
                check(a[0] == center + (if (side > 0) -16 else -11).toFloat() && a[3] == 96f)
                for (i in 0 until east.count * 16 step 16) {
                    check(a[i] >= center - 16 && a[i] < a[i + 2] && a[i + 2] <= center + 16)
                    check(a[i + 1] >= 32f && a[i + 1] < a[i + 3] && a[i + 3] <= 96f)
                }
                if (n in -16..16) checkFace(east, side, stage)
            }
        }
    }

    // Sample the final painted quads, including the mast and hat. A seated
    // face hidden by the Hero's 42-pixel helmet cannot satisfy this check.
    private fun checkFace(batch: LumenQuadBatch, side: Int, stage: Int, blink: Boolean = false) {
        val a = batch.floats
        fun paint(column: Int, up: Int): Int {
            val x = 256 + side * (192 + column + .5f)
            val y = 96f - up - .5f
            for (i in (batch.count - 1) * 16 downTo 0 step 16) {
                if (a[i] <= x && x < a[i + 2] && a[i + 1] <= y && y < a[i + 3]) return i
            }
            error("Missing Sedge at $column, $up")
        }
        val eye = if (stage == 2) 43 else if (blink) 47 else 48
        val iris = paint(6, eye)
        val cheek = paint(4, eye)
        check(a[iris + 8] == 28f / 255f && a[iris + 9] == 21f / 255f && a[iris + 10] == 51f / 255f)
        check(a[cheek + 8] == 1f && a[cheek + 9] == 187f / 255f && a[cheek + 10] == 121f / 255f)
    }
}
