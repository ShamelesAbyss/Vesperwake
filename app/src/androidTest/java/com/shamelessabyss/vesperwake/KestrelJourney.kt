// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Cold branches of Highbough's two airborne saves, before either ledge.
 * Only the real second Jump edge can catch or fold the nightjar here. */
internal object KestrelJourney {
    fun ride(rt: EidolithNativeRuntime, bytes: ByteArray, side: Int) {
        val sid = rt.worldDecode(bytes)
        check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        check(rt.worldReadSnapshot(pose, stock, meta) == 0)
        fun page(n: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        val col = if (side < 0) -64 else 37
        val floor = if (side < 0) -16 else -3
        val lip = if (side < 0) -20 else -6
        val timber = if (side < 0) 24 else 23
        check(page(1)[8] == timber && abs(pose[0] - (col + .5)) < .05)
        var cels = 0
        var coast = false

        fun frame(ground: Boolean, dx: Double): IntArray {
            val p = page(Nightjar.PAGE)
            val bird = Nightjar.read(p)
            val kit = RootsPanel(0, page(1), IntArray(0), IntArray(0))
            val action = TrailPose.choose(kit, ground, false, dx != 0.0, meta[0], true)
            val base = HeroStride.layer(action, kit, ground, false, dx, 0.0, 1.0, meta[0], true, false, bird)
            val shown = Kestrel.layer(base, bird, true)
            check(Kestrel.layer(base, bird, false) == base)
            if (p[10] == 1) {
                check(!ground && bird != null && bird.action == 2 && bird.liftSide == side)
                check(p[7] == col && p[8] == floor && p[9] == side && p[20] == (if (side > 0) 1 else 0))
                check(p[5] == (meta[0] % 240).toInt() && p[11] == 0)
                check(base.slot == 42 + (meta[0] / 7 % 4).toInt())
                val cel = p[5] / 5 % 4
                check(shown.kestrel && shown.airborne && shown.slot == 316 + cel && shown.liftStep == cel)
                check(Kestrel.layer(TrailPose.STOOP, bird, true) == TrailPose.STOOP)
                cels = cels or (1 shl cel)
            } else {
                check(shown == base && !shown.kestrel)
                check(Kestrel.layer(TrailPose.SAIL_0, bird, true) == TrailPose.SAIL_0)
                if (bird?.action == 2) {
                    check(base.slot in 42..45)
                    coast = true
                }
            }
            return p
        }
        fun step(axis: Int = 0, jump: Boolean = false): IntArray {
            val x = pose[0]
            check(rt.worldStepTick(axis.toDouble(), jump, pose, meta) >= 0)
            return frame(meta[2] and 1L != 0L, pose[0] - x)
        }

        // The column survives a cold start, the previous catch does not.
        val cold = frame(false, 0.0)
        check(cold[6] == 1 && cold[7] == col && cold[9] == side && cold[10] == 0)
        var wait = 0
        while (pose[2] <= 0 || pose[1] + .72 < floor - 1.2) {
            check(++wait <= 48)
            val falling = step()
            check(falling[6] == 1 && falling[10] == 0)
        }
        val x = pose[0]
        val caught = step(side, true)
        check(caught[10] == 1 && caught[4] == side && (pose[0] - x) * side > .10)
        check(step()[10] == 1)
        val folded = step(jump = true)
        check(folded[1] == 4 && folded[6] == 1 && folded[10] == 0 && folded[19] == 0)
        check(step()[10] == 0)
        val reopened = step(-side, true)
        check(reopened[10] == 1 && reopened[4] == -side && abs(pose[0] - x) < .001)

        // Catch a real fall, rise past the lip, then steer out of the
        // column. Coasting should restore the ordinary sail before landing.
        val low = pose[1]
        var rise = 0
        while (page(Nightjar.PAGE)[19] == 0) {
            check(++rise <= 50)
            check(step()[10] == 1)
        }
        check(page(Nightjar.PAGE)[19] == side && low - pose[1] > 1.5 && cels == 15)
        check(!coast)
        repeat(10) { step(side) }
        var settled = 0
        while (meta[2] and 1L == 0L) {
            check(++settled <= 90)
            step()
        }
        check(coast && meta[2] and 1L != 0L && abs(pose[1] + .72 - lip) < .085)
        check(abs(pose[0] - (col + side + .5)) < .2 && page(1)[8] == timber)
    }
}
