// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import kotlin.math.abs

/** Branch from Anvil's paid Maul and staircase. All speed, contact,
 * cooldown and jump results come from the ordinary world commands. */
internal object BellvaultJourney {
    private const val UP = 65536 - 100

    private enum class Trial(
        val armed: Boolean = false,
        val side: Int = 1,
        val strides: Int = 14,
        val delay: Int = 0
    ) {
        EAST(true), WEST(true, -1), NINTH(true, strides = 9),
        LAST(true, -1, delay = 19), EXPIRED(true, delay = 20),
        EIGHTH(strides = 8), STILL(strides = 0), SLOW, TILT, MISS
    }

    fun verify(runner: Instrumentation, earned: ByteArray): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            var sid = 0L
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val reply = IntArray(28)
            val words = IntArray(640)
            fun page(n: Int) = IntArray(28).also {
                val code = if (n == 0) 0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid, n, 0, code, it) == 0)
                if (n == 0) check(it[0] == code && it[14] == 0)
            }
            fun save() = checkNotNull(rt.worldEncode())
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun swing(aim: Int, revision: Int = page(0)[10]) =
                rt.waterRoad(sid, revision, 258, aim, reply)
            fun live() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), page(0)))
            fun signal(expected: Int) {
                val p = page(96)
                check(p[25] == expected && p[26] == 0 && p[27] == 0) {
                    "Bellvault at tick ${meta[0]} expected $expected, got ${p.slice(25..27)}"
                }
            }
            fun paid() {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                check(stock.all { it == 0 } && page(1)[8] == 8)
                check(page(5).let { it[21] == 16 && it[17].hasKit(16) })
            }
            var cold = 0
            fun restart(bytes: ByteArray) {
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                open(bytes)
                paid()
                signal(0)
                check(rt.readLeviathanFrame(words) == 8)
                check(words[1] == 0 && words[2] == 0 && words[3] == 0 && words[5] ushr 8 == 0)
                cold++
            }
            fun jump(side: Int, high: Boolean) {
                val y = pose[1]
                val x = pose[0]
                val speed = if (high) -.382 else -.282
                step(side.toDouble(), jump = true)
                check(meta[2] and 7L == 2L && abs(pose[2] - speed) < 1e-6)
                check(abs(pose[1] - y - speed) < 1e-6 && abs(pose[0] - x - .11 * side) < 1e-6)
                signal(0)
                // Steer back in midair. A second press cannot spend the same hit.
                step(-side.toDouble())
                check(abs(pose[0] - x) < 1e-6)
                step(jump = true)
                check(meta[2] and 7L == 2L && abs(pose[2] - speed - .036) < 1e-6)
                signal(0)
                var apex = pose[1]
                repeat(56) {
                    step()
                    apex = minOf(apex, pose[1])
                    if (meta[2] and 1L != 0L) {
                        check(abs(pose[1] - y) < .08 && abs(pose[0] - x) < .01)
                        check(y - apex in if (high) 4.1..4.4 else 2.3..2.4)
                        signal(0)
                        return
                    }
                }
                error("Bellvault missed the level ground at $x")
            }

            restart(earned)
            check(abs(pose[0] - 52.5) < .01 && abs(pose[1] + .72 - 2) < .08)
            lateinit var armed: ByteArray
            lateinit var spent: ByteArray
            for (trial in Trial.entries) {
                open(earned)
                val side = trial.side
                val stale = page(0)[10]
                check(swing(UP, stale) == 1)
                repeat(24 - trial.strides) { step() }
                val input = if (trial == Trial.SLOW) .8 else side.toDouble()
                repeat(trial.strides) {
                    val x = pose[0]
                    val y = pose[1]
                    step(input)
                    check(meta[2] and 5L == 5L && pose[1] == y && abs(pose[0] - x - .11 * input) < 1e-6)
                }
                val before = live()
                val lead = checkNotNull(before.patrol(if (side == 1) 0 else 1))
                val other = checkNotNull(before.patrol(1 - lead.slot))
                check(before.recovery == 0 && before.riposte == 0 && before.contacts == 0)
                check(lead.count == 2 && lead.state == 7 && lead.hp == 40 && words[1] == 0)
                if (trial != Trial.STILL) check((lead.x - pose[0]) * side in 2.0..2.8)
                val aim = if (trial == Trial.MISS) UP else
                    (side * 100 shl 16) or (if (trial == Trial.TILT) 30 else 6)
                check(swing(aim, stale) == 0)
                signal(0)
                val revision = page(0)[10]
                check(swing(aim, revision) == 1)
                val after = live()
                check(after.recovery == 20 && after.riposte == 0 && words[1] == 0)
                val flank = checkNotNull(after.patrol(0))
                if (trial == Trial.MISS) {
                    check(after.contacts == 0 && flank.count == 2 && flank.hp == 40)
                } else {
                    check(after.contacts == 1 && flank.count == 1 && flank.hp == other.hp)
                    check(flank.species == other.species && flank.state == other.state &&
                        flank.x == other.x && flank.y == other.y)
                }
                check(swing(aim, revision) == 0 && swing(aim) == 0)
                for (age in 0..trial.delay) {
                    if (age > 0) step()
                    check(live().recovery == 20 - age)
                    signal(if (trial.armed && age < 20) side * (1120 - age) else 0)
                }
                if (trial == Trial.EAST) armed = save()
                jump(side, trial.armed && trial.delay < 20)
                paid()
                if (trial == Trial.EAST) spent = save()
            }
            // Neither a live prompt nor an already spent jump can survive a
            // process restart. Keep the Maul and all remaining supplies.
            for (bytes in listOf(armed, spent)) {
                restart(bytes)
                jump(1, false)
                paid()
            }
            check(cold == 3)
            return "BELLVAULT_JNI_PASS seed=142 maul=16 warning=24 steps=8,9 sides=1120,-1120 " +
                "recovery=20 jump=382,282 last=19 expired=20 steer=1 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
