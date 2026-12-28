// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import kotlin.math.abs

/** Branch from the actual late Glassfin payout. No world grants or position edits.
 * One lamp stays in the wall while independent replays land on opposite rims. */
internal object WellriseJourney {
    fun verify(runner: Instrumentation, caught: ByteArray): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            var sid = 0L
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val page = IntArray(28)
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun grounded() = meta[2] and 1L != 0L
            fun inventory(lumen: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(ore))
                check(stock.contentEquals(intArrayOf(0, 0, 4, 5, lumen, 0)) &&
                    ore.contentEquals(intArrayOf(0, 3, 0, 0)) &&
                    rt.worldTile(-132, -3) == (if (lumen == 1) 0 else 4) && rt.worldTile(-132, 2) == 3)
            }
            fun open(bytes: ByteArray, lumen: Int) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
                inventory(lumen)
            }
            fun cue(state: Int, left: Int = 0) {
                check(rt.waterRoad(sid, Chandelier.PAGE, 0, RootsPanel.QUERY, page) == 0)
                check(page[12] == state && page[13] == left && (state == 0 ||
                    page[0] == 0x53494c31 && page[1] == -131 && page[2] == 1 && page[3] == 5 &&
                    page[4] == -1 && page[8] == 1000 && page[9] == 1000 && page[10] == 3)) {
                    "Wellrise expected $state/$left at ${pose.toList()} got ${page.toList()}"
                }
            }

            open(caught, 1)
            step()
            check(grounded() && abs(pose[0] + 132.5) <= .21 && abs(pose[1] - .28) < .005)
            cue(1)
            val start = pose[1]
            // The Lumen in the pack alone cannot drive the lift.
            repeat(41) {
                step(jump = it == 0)
                check(pose[1] >= start - 2.36)
                if (!grounded()) cue(0)
            }
            inventory(1)

            open(caught, 1)
            step()
            check(rt.worldPlace(sid, meta[0], -132, -3, 4) == 0)
            inventory(0)
            cue(2)
            val lit = checkNotNull(rt.worldEncode())
            runner.runOnMainSync { rt.close() }
            rt = EidolithNativeRuntime()
            check(rt.start())
            for (x in intArrayOf(-134, -132)) {
                open(lit, 0)
                cue(2)
                for (age in 1..50) {
                    step(jump = age == 1)
                    check(!grounded() && abs(pose[1] - (start - age * .30)) < 1e-8)
                    if (age < 50) cue(3, 50 - age) else cue(0)
                }
                val target = x + .5
                repeat(24) { step(((target - pose[0]) / .11).coerceIn(-1.0, 1.0)) }
                for (i in 1..120) {
                    if (grounded()) break
                    step()
                }
                val rim = checkNotNull(rt.worldElevation(x))
                check(grounded() && abs(pose[0] - target) < .01 && abs(pose[1] + .72 - rim) < .08) {
                    "Wellrise miss at ${pose.toList()} aiming for $target,$rim"
                }
                inventory(0)
                open(checkNotNull(rt.worldEncode()), 0)
            }
            return "WELLRISE_JNI_PASS seed=38 lamp=-132,-3 ticks=50 rims=-134,-132 free=0 lumen=1,0 flint=3 cold=1"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
