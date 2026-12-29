// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Fork the earned Bloom save at the Bell Eater. Only this private runtime
 * can spend its supplies. The live expedition never loads the fork. */
internal object SpindleJourney {
    fun verify(test: Instrumentation, seal: ByteArray): String {
        val rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            var sid = rt.worldDecode(seal)
            check(sid > 0 && seal.contentEquals(rt.worldEncode()))
            val pose = DoubleArray(3)
            val stock = IntArray(6)
            val meta = LongArray(4)
            val minerals = IntArray(4)
            val reply = IntArray(28)
            val frame = IntArray(640)
            fun snapshot() {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(minerals))
            }
            fun page(n: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun wild() = IntArray(28).also {
                check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0 && it[0] == 0x574c4431)
                check(it[12] == 67 && it[14] == 0 && it[24] == 1)
            }
            fun craft(n: Int, verb: Int) {
                val offer = page(n)
                if (n == 5) check(offer[15] == 28 && (3..6).any { offer[it] == verb })
                check(rt.waterRoad(sid, offer[1], verb, 0, reply) == 1)
            }
            fun channel(focus: Int): RootsPanel {
                val kit = page(5)
                val a = page(96)
                check(a[24] == (6 shl 8) + focus && a[25] == 0 && a[26] == 0 && a[27] == 0)
                return RootsPanel(5, kit, IntArray(0), IntArray(0), worn = kit[17],
                    riding = a[16] == 1, crouched = a[16] == 2, guarding = a[17],
                    hooked = a[20] == 1, focusWord = a[24], castWord = a[27])
            }

            snapshot()
            wild()
            val kit = page(5)
            check(kit[21] == 15 && kit[23] == 4 && minerals[0] == 2)
            val lumen = stock[4]
            val copper = minerals[2]
            craft(7, 257)
            craft(5, 212)
            craft(5, 213)
            val equipped = checkNotNull(rt.worldEncode())
            val old = sid
            sid = rt.worldDecode(equipped)
            check(sid > 0 && sid != old && equipped.contentEquals(rt.worldEncode()))
            snapshot()
            // Only the movement packet carries the actual grounded flag.
            val x = pose[0]
            check(rt.worldStepTick(0.0, false, pose, meta) >= 0)
            val before = channel(120)
            check(before.p[21] == 28 && before.worn.hasKit(28) && before.p[23] == 4)
            check(before.p[8] == kit[8] - 1 && stock[4] == lumen - 1 && minerals[2] == copper - 1)
            val aim = (-80 shl 16) or (-60 and 65535)
            val start = meta[0]
            fun fire(vector: Int = aim) = rt.waterRoad(sid, wild()[10], 258, vector, reply)
            fun live() = LeviathanScene.decode(frame, rt.readLeviathanFrame(frame), wild())
            check(rt.waterRoad(old, wild()[10], 258, aim, reply) == -1)
            check(fire() == 1)
            val paid = checkNotNull(SpellSpindle.paid(sid, start, meta[1], aim, start, before))
            check(SpellSpindle.facing(0, paid, false))
            val slots = mutableListOf<Int>()
            for (age in 0 until 14) {
                check(meta[0] == start + age && fire() == 0)
                val panel = channel(60 + age)
                val field = checkNotNull(live())
                check(field.recovery == 14 - age && paid.current(sid, meta[0], meta[1], field, panel))
                if (age == 0) {
                    check(frame[1] == 3)
                    val bolts = 8..20 step 6
                    check(bolts.all { frame[it] and 255 == 3 && frame[it] ushr 16 == 0 && frame[it+3] < 0 })
                    check(bolts.any { frame[it+3] == -676 && frame[it+4] == -507 })
                    check(bolts.any { frame[it+4] < -507 } && bolts.any { frame[it+4] > -507 })
                }
                val base = TrailPose.choose(panel, meta[2] and 1L != 0L, false, pose[0] != x,
                    meta[0], true, field, wild())
                val slot = SpellSpindle.layer(base, panel, true, false, paid, field).slot
                if (slot != slots.lastOrNull()) slots.add(slot)
                check(rt.worldStepTick(0.0, false, pose, meta) >= 0)
            }
            check(slots == (122..127).toList())
            val ready = channel(74)
            val used = rt.readLeviathanFrame(frame)
            check(used >= 8 && frame[0] == 0x4c455631 && frame[5] ushr 16 and 255 == 0)
            check(!paid.current(sid, meta[0], meta[1], LeviathanScene.decode(frame, used, wild()), ready))
            check(fire() == 1)
            val next = checkNotNull(live())
            check(next.recovery == 14 && !paid.current(sid, meta[0], meta[1], next, channel(14)))

            // Return up our shaft and walk east to the original cabin. Both
            // trials start from the same save with no patrol or open parry.
            sid = rt.worldDecode(equipped)
            check(sid > 0)
            snapshot()
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun grounded() = meta[2] and 1L != 0L
            val lip = checkNotNull(rt.worldElevation(pose[0].toInt())) - 2
            var steps = 0
            while (pose[1] >= lip) {
                check(++steps <= 2000)
                val w = wild()
                if (w[9] == 83 || w[9] == 92) check(rt.waterRoad(sid, w[10], w[9], 4, reply) == 1)
                step()
            }
            var stuck = 0
            steps = 0
            while (abs(238.5 - pose[0]) >= .03 || !grounded()) {
                check(++steps <= 800)
                val prev = pose[0]
                step(((238.5 - prev) / .11).coerceIn(-1.0, 1.0), stuck > 2 && grounded())
                stuck = if (prev == pose[0]) stuck + 1 else 0
            }
            val home = checkNotNull(rt.worldEncode())
            for (precise in listOf(false, true)) {
                sid = rt.worldDecode(home)
                check(sid > 0 && home.contentEquals(rt.worldEncode()))
                check(live() == null && frame[3] == 0)
                check(fire(65536 - 100) == 1 && checkNotNull(live()).patrol(1) != null)
                repeat(58) { step() }
                check(rt.waterRoad(sid, wild()[10], 262, 0, reply) == 1)
                repeat(7) { step() }
                check(checkNotNull(live()).riposte == 90 && frame[7] == 2)
                repeat(13) { step(-1.0) }
                val west = pose[0]
                step()
                check(grounded() && pose[0] == west)
                val open = checkNotNull(live())
                val hunter = checkNotNull(open.patrol(0))
                check(open.riposte == 76 && hunter.species == 25 && hunter.hp == 16)
                val dx = hunter.x - west
                val dy = hunter.y - pose[1]
                val d = hypot(dx, dy)
                check(d > 4.0 && d <= 9.0 && dx > 0)
                val vy = if (precise) (100 * dy / d).roundToInt() else -15
                val vector = ((100 * dx / d).roundToInt() shl 16) or (vy and 65535)
                val prior = channel(120)
                check(prior.guarding == 3 && fire(vector) == 1)
                val volley = checkNotNull(live())
                check(volley.riposte == (if (precise) 0 else 76) && frame[1] == 3)
                val shot = checkNotNull(SpellSpindle.paid(sid, meta[0], meta[1], vector, meta[0], prior, volley, pose[0], pose[1]))
                val current = channel(60)
                check(shot.needle == precise && shot.current(sid, meta[0], meta[1], volley, current))
                val brace = TrailPose.choose(current, grounded(), false, pose[0] != west, meta[0], true, volley, wild())
                check(brace == TrailPose.BRACE)
                val cast = SpellSpindle.layer(brace, current, true, false, shot, volley)
                check(cast == if (precise) TrailPose.CHANNEL_0 else TrailPose.BRACE)
                val body = GuardMotion.layer(cast, current, volley.riposte, GuardMotion.QUIET, true)
                check(body == if (precise) TrailPose.CHANNEL_0 else TrailPose.GUARD_BRACE)
                repeat(11) { step() }
                val result = checkNotNull(live())
                check(result.contacts == if (precise) 3 else 2)
                check(result.patrol(0)?.species == if (precise) 29 else 25)
            }
            return "SPINDLE_JNI_PASS seed=1963716225 seal=2 staff=28 cost=1,1,1 " +
                "focus=120,60,74,14 recovery=14,0 fan=3 reopen=1 poses=${slots.size} " +
                "NEEDLE_JNI_PASS guard=3 riposte=76,0 focus=120,60 slot=122 hit=11 miss=76 " +
                HushbellJourney.verify(rt, home)
        } finally {
            test.runOnMainSync { rt.close() }
        }
    }
}
