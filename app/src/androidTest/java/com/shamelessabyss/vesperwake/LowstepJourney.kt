// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.SurveyorFlight
import kotlin.math.abs
import kotlin.math.floor

/** Six of the eight logs from Sporelight buy two Camp spans above the
 * cave floor. Down is submitted through the same one-tick command as play. */
internal object LowstepJourney {
    fun verify(rt: EidolithNativeRuntime, earned: ByteArray): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val reply = IntArray(28)
        val hero = Sandbox(142)
        val flight = SurveyorFlight()
        var dx = 0.0
        var dy = 0.0
        var sid = 0L
        fun save() = checkNotNull(rt.worldEncode())
        fun page(n: Int = 6) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        fun stance(low: Boolean, drop: Int = 0): TrailPose {
            val body = page(96)
            check(body[16] == (if (low) 2 else 0) && body[25] == drop && body[26] == 0 && body[27] == 0) {
                "Lowstep tick ${meta[0]} at ${pose.contentToString()} stance=${body[16]} cue=${body.slice(25..27)}"
            }
            val gear = page(5)
            val kit = RootsPanel(0, gear, IntArray(0), IntArray(0), worn = gear[17],
                crouched = body[16] == 2, guarding = body[17], castX = body[25], castY = body[26], castWord = body[27])
            val ground = meta[2] and 1L != 0L
            val chosen = TrailPose.choose(kit, ground, false, abs(dx) > 1e-9, meta[0], true)
            val base = Arcfall.layer(chosen, kit, flight.pose, flight.landingAge, dy, true)
            val shown = Lowstep.layer(base, kit, ground, pose[0], dx, dy, meta[0], true)
            check(Lowstep.layer(base, kit, ground, pose[0], dx, dy, meta[0], false) == base)
            when {
                drop >= 507 -> check(shown == TrailPose.LOW_REST)
                drop >= 505 -> check(shown == TrailPose.LOW_IN)
                drop >= 503 -> check(shown == TrailPose.LOW_RELEASE)
                drop >= 501 -> check(shown == TrailPose.AIR_FALL)
                low && abs(dx) > 1e-9 -> check(shown.lowStep in 0..7)
                low -> check(shown.lowStep in 8..11)
                else -> check(shown == base && !shown.lowstep)
            }
            if (low && kit.worn != 0) {
                val batch = LumenQuadBatch(64, 2).apply { artReady = true }
                check(!kit.outfit(batch, 128f, 128f, 32f, dx < 0, 0, false, pose = shown))
                check(batch.count > 2 && batch.dropped == 0)
            }
            return shown
        }
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(save()))
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            check(stock.contentEquals(intArrayOf(0, 1, 16, 8, 0, 0)))
            flight.clear()
            dx = 0.0
            dy = 0.0
            stance(false)
        }
        fun down(tick: Long) = rt.waterRoad(sid, tick.toInt(), 264, 1, reply)
        fun step(axis: Double = 0.0, lower: Boolean = false, jump: Boolean = false): Int {
            val tick = meta[0]
            if (lower) check(down(tick) == 1 && down(tick) == 0)
            val x = pose[0]
            val y = pose[1]
            val flags = rt.worldStepTick(axis, jump, pose, meta)
            check(flags >= 0 && meta[2] == flags.toLong() && meta[0] == tick + 1)
            dx = pose[0] - x
            dy = pose[1] - y
            hero.applyAuthoritativeMotion(pose[0], pose[1], pose[2], flags and 2 != 0, flags and 1 != 0, meta[0])
            flight.observe(hero)
            return flags
        }
        fun camp(verb: Int, floor: Int) {
            val offer = page()
            check(offer[15] == -20 && offer[16] == floor && (3..6).any { offer[it] == verb })
            check(rt.waterRoad(sid, offer[1], verb, 0, reply) == 1)
            check(rt.waterRoad(sid, offer[1], verb, 0, reply) == 0)
        }
        // Each paid three-board lip straddles the two RRT1 view masks.
        // They remain air in the solid terrain, even while supporting weight.
        fun spans(vararg rows: Int) {
            check(abs(pose[0] + 19.5) < 1e-6 && page()[8] == 8 - 3 * rows.size)
            val west = page(117)
            val east = page(118)
            val top = floor(pose[1]).toInt() - 12
            for (i in west.indices) {
                val built = i + top in rows
                check(west[i] == if (built) Int.MIN_VALUE else 0)
                check(east[i] == if (built) 3 else 0)
            }
            for (x in -21..-19) {
                check(rt.worldTile(x, 40) == 0 && rt.worldTile(x, 42) == 0 && rt.worldTile(x, 44) == 3)
            }
        }
        fun ascend(row: Int) {
            // Jump wins over simultaneous down and passes the new lip.
            check(step(lower = true, jump = true) and 3 == 2 && pose[2] < 0)
            stance(false)
            var above = false
            for (i in 2..45) {
                val flags = step()
                if (pose[1] + .72 < row && pose[2] < 0) above = true
                if (flags and 4 != 0) {
                    check(above && abs(pose[1] + .72 - row) < 1e-6 && pose[2] == 0.0)
                    stance(false)
                    return
                }
            }
            error("Jump did not land on $row")
        }
        fun descend(row: Int) {
            // Hold well past contact. The second platform needs a new edge.
            for (i in 1..36) {
                val prior = pose[1]
                val flags = step(lower = true)
                if (i <= 10) {
                    check(pose[1] > prior && pose[2] > 0 && flags and 4 == 0)
                    stance(false, if (i <= 8) 509 - i else 0)
                } else {
                    check(flags and 1 != 0 && abs(pose[1] + .72 - row) < .03)
                    stance(true)
                }
            }
            check(pose[2] == 0.0 && page()[16] == row)
            step()
            stance(false)
        }

        open(earned)
        val start = pose[0]
        for (axis in doubleArrayOf(-1.0, 1.0)) {
            val beats = mutableSetOf<Int>()
            repeat(32) {
                val x = pose[0]
                check(step(axis, lower = true) and 1 != 0)
                check(abs(pose[0] - x - .0352 * axis) < 1e-6 && pose[2] == 0.0)
                beats.add(stance(true).lowStep)
            }
            check(beats.size == 8)
        }
        check(abs(pose[0] - start) < 1e-6)
        repeat(10) {
            check(down(meta[0] - 1) == 0)
            val x = pose[0]
            check(step(-1.0) and 1 != 0 && abs(pose[0] - x + .11) < 1e-6)
            stance(false)
        }
        spans()
        camp(265, 44)
        ascend(42)
        spans(42)
        camp(265, 42)
        ascend(40)
        spans(40, 42)
        val upper = save()

        // One free-build board a single row below the upper span catches
        // the Hero before the normal eight-tick drop cue has run its course.
        val plan = page(112)
        check(plan[0] == 0x41524331 && plan[12] == 0x5350414e && plan[9] == 2)
        val index = (41 - plan[11]) * 25 + (-20 - plan[10])
        val board = page(114 + index / 200)
        check(board[1] == plan[1] && (board[3 + index % 200 / 8] ushr (4 * (index % 8))) and 15 == 0)
        check(rt.waterRoad(sid, plan[1], 278, (9 shl 10) or index, reply) == 1)
        check(page()[8] == 1 && page(118)[14] == 1)
        for (i in 1..6) {
            check(step(lower = true) and 4 == 0)
            stance(false, 509 - i)
        }
        check(step(lower = true) and 4 != 0 && abs(pose[1] - 40.28) < 1e-6)
        stance(false)
        repeat(8) {
            check(step(lower = true) and 1 != 0 && page()[16] == 41)
            stance(true)
        }

        open(upper)
        spans(40, 42)
        check(down(meta[0] - 1) == 0)
        check(step() and 1 != 0 && page()[16] == 40)
        stance(false)
        descend(42)
        spans(40, 42)
        camp(266, 42)
        spans(42)
        descend(44)
        spans(42)
        camp(266, 44)
        spans()
        open(save())
        spans()
        // Craft and equip a spear from the returned boards. The crouched
        // outfit keeps the weapon on the pack and both hands free.
        for (verb in intArrayOf(212, 213)) {
            val p = page(5)
            check(p[15] == 1 && (3..6).any { p[it] == verb })
            check(rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
        }
        check(page(5)[17] == 1 && page()[8] == 7)
        for (axis in doubleArrayOf(-1.0, 1.0)) {
            step(axis, lower = true)
            stance(true)
        }
        open(earned)
        check(page()[8] == 8 && page()[16] == 44)
        return "LOWSTEP_JNI_PASS seed=142 floor=44 crouch=2 spans=2 drop=40,42,44 held=1 timber=8 stale=0 cold=1"
    }
}
