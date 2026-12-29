// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Two cold starts from the same earned grove. The only difference on
 * the return walk is a single axe stroke against the eastern Moon fir. */
internal object HedgerowJourney {
    fun verify(runner: Instrumentation): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x3232323232323232L
            val start = checkNotNull(rt.forgeBirth(13, UUID(id, id), 0, 1, null, IntArray(24), 0))
            var sid = rt.worldDecode(start)
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val reply = IntArray(28)
            fun page(n: Int) = IntArray(28).also {
                val query = if (n == 0) 0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid, n, 0, query, it) == 0)
                if (n == 0) check(it[0] == query)
            }
            fun grove(verb: Int) {
                val p = page(1)
                val side = (3..6).first { p[it] == verb } + 3
                check(rt.waterRoad(sid, p[1], verb, side, reply) == 1)
                check(rt.waterRoad(sid, p[1], verb, side, reply) == 0)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun idle(ticks: Int) = repeat(ticks) { step() }
            fun grounded() = meta[2] and 1L != 0L
            fun walk(column: Int) {
                repeat(600) {
                    val dx = column + .5 - pose[0]
                    if (abs(dx) < .01 && grounded()) return
                    val old = pose[0]
                    val axis = (dx / .11).coerceIn(-1.0, 1.0)
                    step(axis)
                    if (abs(old - pose[0]) < .001 && grounded() && abs(dx) > .01) step(axis, true)
                }
                error("Hedgerow approach to $column blocked at ${pose.contentToString()}")
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Hedgerow quarry $x,$y returned $result")
                    }
                }
                error("Incomplete quarry cut $x,$y")
            }
            fun replant(x: Int): Long {
                val p = page(1)
                check(p.slice(15..20) == listOf(x, 4, 2, 13, 3, 3))
                repeat(3) {
                    grove(124)
                    idle(15)
                }
                idle(30)
                grove(125)
                check(page(1)[25] == 1)
                val window = page(107)
                check(window.slice(0..6) == listOf(0x49524731, 1, x, 4, 13, 3060, 2295))
                grove(126)
                check(page(1)[25] == 0)
                return meta[0] + window[6]
            }
            // At x59 the western tree is three columns behind, the eastern
            // one four ahead. Both must still be rooted at the dry crossing.
            fun trees(stage: Int, hp: Int) {
                check(abs(pose[0] - 59.5) < .01 && (pose[1] + .72).roundToInt() == 4)
                check(page(39).slice(7..11) == listOf(56, 4, stage, 13, hp))
                check(page(41).slice(0..4) == listOf(63, 4, stage, 13, hp))
                val cells = ByteArray(32)
                check(rt.worldSampleViewport(56, 2, 8, 2, cells, true) == 16)
                check((0 until 16).all { cells[it].toInt() == 0 })
                check((56..63).all { rt.worldTile(it, 4) in 1..3 })
            }

            idle(30)
            check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock.all { it == 0 })
            check(abs(pose[0] - 90.5) < .01)
            for (verb in 120..123) grove(verb)
            // Leave the first-tool grace period. The return lane lies
            // 31 tiles west of spawn, beyond the 24-column starting reserve.
            for (y in -1..2) cut(91, y)
            for (y in -1..1) cut(92, y)
            val chime = page(0)
            check(chime[9] == 99 && rt.waterRoad(sid, chime[10], 99, 4, reply) == 1)
            walk(61)
            walk(62)
            val eastDue = replant(63)
            walk(57)
            val westDue = replant(56)
            walk(59)
            trees(1, 0)
            // The first survey at or after each IRG1 deadline grows the tree.
            idle((maxOf(eastDue, westDue) - meta[0]).toInt() + 30)
            trees(2, 3)
            val grown = checkNotNull(rt.worldEncode())
            var cold = 0
            fun returnWalk(nick: Boolean): IntArray {
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                sid = rt.worldDecode(grown)
                check(sid > 0 && grown.contentEquals(rt.worldEncode()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && meta[3] == 0L)
                trees(2, 3)
                cold++
                for (x in intArrayOf(63, 56)) {
                    walk(x)
                    val fir = page(1)
                    check(fir[15] == x && fir[19] == fir[20] && 131 in fir.slice(3..6))
                    if (nick && x == 63) grove(124)
                }
                walk(59)
                check(page(39)[11] == 3 && page(41)[4] == if (nick) 2 else 3)
                val bear = page(0)
                check(bear[1] == 29 && bear[22] and 1 == 1 && page(1)[7] == 100)
                return bear
            }
            // The return to x59 lands 28 ticks before the bear would lunge.
            // Compare the same two instants with and without a healthy pair.
            val intact = returnWalk(false)
            val arrival = meta[0]
            check(intact[5] == 12) { "Expected shelter at ${meta[0]}: ${intact.contentToString()}" }
            idle(28)
            val safe = page(0)
            check(safe[1] == 29 && safe[5] !in 8..9 && page(1)[7] == 100)
            val damaged = returnWalk(true)
            check(meta[0] == arrival)
            check(damaged[5] == 8) { "Expected warning at ${meta[0]}: ${damaged.contentToString()}" }
            idle(28)
            val strike = page(0)
            check(strike[1] == 29 && strike[5] == 9)
            return "HEDGEROW_JNI_PASS seed=13 firs=56,63 foot=59,4 bear=${intact[1]} " +
                "ward=${intact[5]} nick=${damaged[5]} lunge=${strike[5]} hp=100 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
