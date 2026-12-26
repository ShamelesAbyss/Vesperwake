// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.util.Log
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sign

/** Detached Tiny world. Only ordinary JNI movement, Grove actions and save bytes.
 * No player slots, fixture edits, clock jumps or waits for wall-clock time. */
internal object OwlJourney {
    private const val WLF1 = 0x574c4631
    private const val MOON_FIR = 13
    private const val OWL = 28
    private const val SAPLING = 1
    private const val MATURE = 2
    private const val STUMP = 6

    fun verify(runner: Instrumentation) {
        if (!BuildConfig.EIDOLITH_NATIVE) return
        val rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x1919191919191919L
            val start = checkNotNull(rt.createWatershed(83, UUID(id, id), 0, 1, null, unified = true))
            var sid = rt.worldDecode(start)
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(3)
            val snapshot = LongArray(4)
            val page = IntArray(28)
            val scratch = IntArray(28)
            fun step(axis: Double = 0.0) {
                check(rt.worldStepTick(axis, false, pose, meta) >= 0)
            }
            fun idle(ticks: Int) = repeat(ticks) { step() }
            fun read(n: Int, query: Int = RootsPanel.QUERY) {
                check(rt.waterRoad(sid, n, 0, query, page) == 0)
            }
            fun grove() {
                read(1)
                check(page[0] == RootsPanel.QUERY)
            }
            fun use(verb: Int) {
                grove()
                val slot = (3..6).firstOrNull { page[it] == verb }
                    ?: error("Grove missing $verb at tick ${meta[0]} in ${page.contentToString()}")
                check(rt.waterRoad(sid, page[1], verb, slot + 3, scratch) == 1)
                check(rt.waterRoad(sid, page[1], verb, slot + 3, scratch) == 0)
            }
            fun reopen() {
                val bytes = checkNotNull(rt.worldEncode())
                val old = sid
                sid = rt.worldDecode(bytes)
                check(sid > 0 && sid != old && bytes.contentEquals(rt.worldEncode()))
            }
            fun walkTo(x: Int) {
                // The seed 83 route stays on graded ground east of spawn.
                for (i in 0 until 220) {
                    val dx = x + .5 - pose[0]
                    if (abs(dx) < .06) break
                    step(sign(dx))
                }
                idle(12)
                check(abs(x + .5 - pose[0]) < .06 && (meta[2] and 1L) != 0L) {
                    "Could not reach $x from ${pose.contentToString()}"
                }
            }
            fun stage(x: Int): Int {
                // RRT1 page 40 contains four seven-word trees from the
                // player column. Both stops stand one column west of a fir.
                read(40)
                check(page[7] == x && page[8] == 4 && page[10] == MOON_FIR)
                return page[9]
            }
            fun fell(x: Int) {
                grove()
                check(page[15] == x && page[16] == 4 && page[18] == MOON_FIR)
                val bites = page[19]
                check(bites in 1..6)
                repeat(bites) {
                    use(124)
                    idle(15)
                }
                idle(30)
                use(125)
                check(stage(x) == STUMP)
            }

            idle(30)
            for (verb in 120..123) use(verb)
            walkTo(328)
            fell(329)
            use(126)
            check(stage(329) == SAPLING)
            // A Moon Fir takes up to 51 s plus one growth beat at 60 Hz.
            for (second in 0 until 52) {
                idle(60)
                if (stage(329) == MATURE) break
            }
            check(stage(329) == MATURE)
            reopen()
            check(stage(329) == MATURE)
            walkTo(331)
            fell(332)
            grove()
            check(page[8] == 22 && page[25] == 1)
            val stock = IntArray(6)
            check(rt.worldReadSnapshot(pose, stock, snapshot) >= 0)
            idle(600)
            check(stage(332) == STUMP)
            reopen()
            check(stage(332) == STUMP)

            var airborne = false
            var landed = false
            // Observe the seed carrier on the ordinary wildlife cadence.
            // Its home identifies this delivery even if other owls are nearby.
            repeat(40) {
                idle(3)
                if (!landed) {
                    read(1, WLF1)
                    check(page[0] == WLF1)
                    if (page[1] == OWL && page[8] == 332 && page[9] == 4) {
                        check(page[2] == 332 * 16 + 8)
                        if (page[5] == 1 && page[3] < 4 * 16 - 8) airborne = true
                        if (page[5] == 11 && page[3] == 4 * 16 - 8) landed = airborne
                    }
                }
            }
            check(landed && stage(332) == SAPLING) { "No owl delivery at 332 on Tiny seed 83" }
            reopen()
            idle(120)
            check(stage(332) == SAPLING)
            grove()
            check(page[8] == 22 && page[25] == 1)
            val after = IntArray(6)
            check(rt.worldReadSnapshot(pose, after, snapshot) >= 0 && after.contentEquals(stock))
            Log.i("Cloudpine", "OWL_JNI_PASS seed=83 tree=329 delivery=332 timber=22 seeds=1 reopen=3 ticks=${meta[0]}")
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
