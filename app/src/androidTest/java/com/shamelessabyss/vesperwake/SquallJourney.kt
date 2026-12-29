// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Tiny 142, Fatebound. Trade for the light and use the pit's own stone
 * to climb back out. The only save is an ordinary in-memory expedition. */
internal object SquallJourney {
    fun verify(runner: Instrumentation): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x2323232323232323L
            val start = checkNotNull(rt.forgeBirth(142, UUID(id, id), 0, 1, null, IntArray(24), 0))
            var sid = rt.worldDecode(start)
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val reply = IntArray(28)
            fun page(n: Int) = IntArray(28).also {
                val code = if (n == 0) 0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid, n, 0, code, it) == 0 && it[0] == code)
            }
            fun use(n: Int, verb: Int) {
                val p = page(n)
                check(verb in p.slice(3..6))
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
            }
            fun hunt(p: IntArray, verb: Int) {
                check(p[26] == verb) { "Expected $verb at tick ${meta[0]}: ${p.contentToString()}" }
                check(rt.waterRoad(sid, p[10], verb, 5, reply) == 1)
                check(rt.waterRoad(sid, p[10], verb, 5, reply) == 0)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun grounded() = meta[2] and 1L != 0L
            fun row() = (pose[1] + .72).roundToInt()
            fun walk(column: Int) {
                repeat(256) {
                    val dx = column + .5 - pose[0]
                    if (abs(dx) < .01 && grounded()) return
                    step((dx / .11).coerceIn(-1.0, 1.0))
                }
                error("Blocked on the way to $column at ${pose.contentToString()}")
            }
            fun settle(y: Int) {
                repeat(120) {
                    step()
                    if (grounded() && row() == y) return
                }
                error("No landing at $y")
            }
            fun cut(y: Int) {
                check(grounded() && row() == y)
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], 42, y)) {
                        2 -> Unit
                        3 -> return settle(if (y == 13) 17 else y + 1)
                        else -> error("Pit cut 42,$y returned $result")
                    }
                }
                error("Pit cut timed out at $y")
            }
            fun place(x: Int, y: Int) {
                check(rt.worldPlace(sid, meta[0], x, y, 3) == 0 && rt.worldTile(x, y) == 3)
            }
            fun climb(y: Int) {
                step()
                step(jump = true)
                repeat(15) {
                    step()
                    if (pose[1] + .72 < y) {
                        place(42, y)
                        return settle(y)
                    }
                }
                error("No room for foothold at $y")
            }
            fun perch() {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                check(stock.contentEquals(intArrayOf(0, 0, 0, 1, 1, 0))) { stock.contentToString() }
                check(page(6)[13] == 1 && abs(pose[0] - 42.5) < .01 && row() == -1)
                for (x in 41..43) {
                    check(rt.worldTile(x, -1) == 3)
                    check((-7..-2).all { rt.worldTile(x, it) == 0 })
                    if (x != 42) check((0..1).all { rt.worldTile(x, it) == 0 })
                }
                val p = page(0)
                check(p[14] == 0 && p[12] == 0 && p[22] and 1 == 0)
            }
            repeat(30) { step() }
            check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock.all { it == 0 })
            check(page(4)[21] == 42 && page(0)[24] == NativeAffliction.resolve(142, 0))
            for (verb in 120..123) use(1, verb)
            walk(48)
            repeat(page(1)[19]) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            walk(52)
            use(3, 163)
            use(3, 164)
            walk(42)
            for (y in 2..13) cut(y)
            for (y in 15 downTo -1 step 2) climb(y)
            for (x in intArrayOf(41, 43)) {
                step()
                place(x, -1)
            }
            // On this seed the first weather boundary changes the offer.
            perch()
            check(meta[0] in 1L..1799L)
            repeat(1799 - meta[0].toInt()) { step() }
            val dry = page(0)
            check(page(6)[26] and 1 == 0 && dry[11] != 4 && dry[26] != 85)
            check(rt.waterRoad(sid, dry[10], 85, 5, reply) == 0)
            step()
            val rain = meta[0]
            check(rain == 1800L && page(6)[26] and 1 == 1)
            val offer = page(0)
            check(offer[11] == 4 && offer[22] and 1 == 0) { offer.contentToString() }
            hunt(offer, 85)
            // The normal-difficulty fight advances every five world ticks.
            repeat(5) { step() }
            val live = page(0)
            check(live[11] == 4 && live[12] > 0 && live[14] == 1) { live.contentToString() }
            check(live[8] == 86 && live[9] == 87 && live[15] > 0 && live[19] > 0)
            check(live[21] == 42 && live[22] == -1)
            hunt(live, 90)
            perch()

            val saved = checkNotNull(rt.worldEncode())
            runner.runOnMainSync { rt.close() }
            rt = EidolithNativeRuntime()
            check(rt.start())
            sid = rt.worldDecode(saved)
            check(sid > 0 && saved.contentEquals(rt.worldEncode()))
            perch()
            val back = page(0)
            check(page(6)[26] and 1 == 1 && back[11] == 4 && back[26] == 85)
            return "SQUALL_JNI_PASS seed=142 perch=42,-1 rain=$rain boss=${back[11]} " +
                "call=1 withdraw=1 chime=0 stone=${stock[3]} lumen=${stock[4]} cold=1"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
