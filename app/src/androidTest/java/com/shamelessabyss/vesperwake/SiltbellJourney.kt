// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Follow the local clay-bank guide on a new Tiny expedition. All cuts,
 * construction, water, mineral stock and saves belong to Rust. */
internal object SiltbellJourney {
    private const val SIL = 0x53494c31
    private const val SEAL = -131
    private const val CUP = -132

    fun verify(runner: Instrumentation, checkpoint: ((ByteArray) -> Unit)? = null): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x2323232323232323L
            var sid = rt.worldDecode(checkNotNull(rt.forgeCreate(38, UUID(id, id), 0, 1, null, IntArray(24))))
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            fun inventory() {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(ore))
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) {
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            }
            fun grounded() = meta[2] and 1L != 0L
            fun floor() = (pose[1] + .72).roundToInt()
            fun settle() {
                repeat(120) {
                    step()
                    if (grounded()) return
                }
                error("No bank under ${pose.contentToString()}")
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Siltbell cut $x,$y returned $result at ${meta[0]}")
                    }
                }
                error("Unfinished cut at $x,$y")
            }
            fun stone(x: Int, y: Int) {
                step()
                check(rt.worldPlace(sid, meta[0], x, y, 3) == 0 && rt.worldTile(x, y) == 3)
            }
            fun page() = IntArray(28).also {
                check(rt.waterRoad(sid, Chandelier.PAGE, 0, RootsPanel.QUERY, it) == 0)
            }
            fun pan(stage: Int, x: Int = 0, y: Int = 0, depth: Int = 0, flint: Int = 0) = page().also {
                check(it.slice(0..6) == listOf(SIL, SEAL, 1, stage, -1, x, y) &&
                    it.slice(8..10) == listOf(depth, depth, flint)) { it.contentToString() }
                val site = checkNotNull(Chandelier.read(it))
                check(site.pan && site.stage == stage && site.sealAt(SEAL, 1) == (stage == 3))
                inventory()
                check(ore[1] == flint)
            }
            var cold = 0
            fun reopen() {
                val bytes = checkNotNull(rt.worldEncode())
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
                cold++
            }

            inventory()
            check(stock.all { it == 0 } && ore.all { it == 0 })
            repeat(30) { step() }
            var stuck = 0
            var steps = 0
            while (abs(pose[0] + 132.5) >= .05) {
                check(++steps <= 6000) { "Blocked at ${pose.contentToString()}" }
                val old = pose[0]
                step(((-132.5 - old) / .11).coerceIn(-1.0, 1.0), stuck == 1 && grounded())
                if (!grounded()) continue
                stuck = if (old == pose[0]) stuck + 1 else 0
                if (stuck == 4) {
                    // Harvest each of the four moss lips and step onto it.
                    val col = floor(pose[0]).toInt()
                    val row = floor()
                    val lip = when (col) {
                        -60 -> -22
                        -61 -> -24
                        -62 -> -26
                        -63 -> -28
                        else -> error("Unexpected cliff at $col,$row")
                    }
                    check(rt.worldTile(col - 1, lip) == 1)
                    cut(col - 1, lip)
                    step()
                    step(jump = true)
                    var flight = 0
                    while (pose[1] + .72 >= row - 2) {
                        check(++flight <= 15)
                        step()
                    }
                    check(rt.worldPlace(sid, meta[0], col, row - 2, 1) == 0)
                    settle()
                    check(floor() == row - 2)
                    stuck = 0
                }
            }
            if (!grounded()) settle()
            for (row in -15..-8) {
                check(floor() == row)
                cut(-133, row)
                settle()
            }
            check(floor() == 1)
            pan(0, CUP, 1)
            cut(CUP, 1)
            if (pan(1, CUP, 2)[11] == 1) {
                repeat(3) { step(1.0) }
                check(pan(1, CUP, 2)[11] == 0)
            }
            cut(CUP, 2)
            pan(2, CUP, 2)
            val lining = stock[3]
            check(lining >= 4)
            stone(CUP, 2)
            val ready = pan(3, SEAL, 1)
            check(stock[3] == lining - 1)
            reopen()
            check(pan(3, SEAL, 1).contentEquals(ready))
            val earth = stock[2]
            cut(SEAL, 1)
            pan(4, flint = 2)
            check(stock[2] == earth + 1 && stock[3] == lining - 1)
            reopen()
            pan(4, flint = 2)
            repeat(12) { step() }
            pan(4, depth = 500, flint = 2)
            repeat(108) { step() }
            val full = pan(5, depth = 1000, flint = 2)
            reopen()
            check(pan(5, depth = 1000, flint = 2).contentEquals(full))
            val shore=checkNotNull(rt.worldEncode())
            checkpoint?.invoke(shore)
            val glass=GlassfinJourney.verify(runner,shore)

            // Spend both flints, then seal and reopen the very same pool.
            check(rt.worldCraft(2, 1))
            inventory()
            check(ore[0] == 1 && ore[1] == 0 && stock[3] == lining - 2)
            stone(SEAL, 1)
            stone(CUP, 1)
            reopen()
            check(page()[0] != SIL)
            cut(CUP, 1)
            cut(SEAL, 1)
            reopen()
            inventory()
            check(ore[0] == 1 && ore[1] == 0 && stock[3] == lining - 2)
            cut(CUP, 2)
            inventory()
            check(page()[0] != SIL && stock[3] == lining - 1)
            stone(CUP, 2)
            repeat(120) { step() }
            reopen()
            pan(5, depth = 1000)
            check(ore[0] == 1 && stock[3] == lining - 2)
            return "SILTBELL_JNI_PASS seed=38 bank=-131,1 cup=-132,1 fill=0,500,1000 " +
                "flint=2 knife=1 repeat=0 cold=$cold\n$glass"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
