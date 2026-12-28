// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation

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
            fun fire() = rt.waterRoad(sid, wild()[10], 258, aim, reply)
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
            return "SPINDLE_JNI_PASS seed=1963716225 seal=2 staff=28 cost=1,1,1 " +
                "focus=120,60,74,14 recovery=14,0 fan=3 reopen=1 poses=${slots.size}"
        } finally {
            test.runOnMainSync { rt.close() }
        }
    }
}
