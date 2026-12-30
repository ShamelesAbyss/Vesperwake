// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Same untouched Convergence birth and same high miss. The first hunter
 * must still fire after cover delays it. No combat commands grant cover. */
internal object PollenveilJourney {
    fun verify(rt: EidolithNativeRuntime, arrive: () -> Long): String {
        val pos = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val words = IntArray(640)
        val out = IntArray(28)
        val batch = LumenQuadBatch(64)
        fun trial(lowerFrom: Int, expected: Int): Int {
            val sid = arrive()
            fun page(n: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun wild() = IntArray(28).also {
                check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0)
                check(it[0] == 0x574c4431 && it[24] == 3 && it[22] and 1 == 0 && it[12] == 0 && it[14] == 0)
            }
            check(rt.worldReadSnapshot(pos, stock, meta) == 0 && stock.all { it == 0 })
            check(meta[0] == 212L && abs(pos[0] - 89.5) < .03 && abs(pos[1] + .72 + 20) < .03)
            repeat(660) { check(rt.worldStepTick(0.0, false, pos, meta) >= 0) }
            val bed = page(100)
            check(meta[0] == 872L && bed[0] == 0x43524231 && bed[1] == 2 && bed[3] in 1..8)
            check(BlightFlora.ripeVine(bed))
            check(!BlightFlora.ripeVine(bed.copyOf().apply { this[1]=1 }))
            check(!BlightFlora.ripeVine(bed.copyOf().apply { for(i in 0 until this[3])this[6+i*3]=7 }))
            check(!BlightFlora.ripeVine(bed.copyOf().apply { this[3]=9 }))
            check((0 until bed[3]).any { i ->
                val at = 4 + i * 3
                bed[at] == 89 && bed[at + 1] == -20 && bed[at + 2] in 8..15
            })
            check(rt.waterRoad(sid, wild()[10], 258, 65536 - 100, out) == 1)
            var warnings = 0
            for (tick in 1..17 + expected) {
                val low = tick >= lowerFrom
                if (low) check(rt.waterRoad(sid, meta[0].toInt(), 264, 1, out) == 1)
                check(rt.worldStepTick(0.0, false, pos, meta) >= 0 && meta[0] == 872L + tick)
                check(page(96)[16] == if (low) 2 else 0)
                val used = rt.readLeviathanFrame(words)
                val scene = checkNotNull(LeviathanScene.decode(words, used, wild()))
                val actor = checkNotNull(scene.patrol(0))
                check(actor.count == 2 && actor.hostile && actor.species == 27)
                val fire = tick == 17 + expected
                val state = when { tick < 17 -> 6; fire -> 8; else -> 7 }
                check(actor.state == state && words[1] == if (fire) 1 else 0) {
                    "Pollenveil down from $lowerFrom tick $tick state ${actor.state} shots ${words[1]}"
                }
                // The gameplay scene emits the full amber ring on every
                // warning tick, including with decorative animation off.
                for (motion in listOf(false, true)) {
                    batch.clear()
                    scene.background(batch, 256f, 192f, actor.x, actor.y, 32f, pos[0], meta[0], motion)
                    check(batch.dropped == 0 && batch.count >= 2 && batch.floats[4] == 27f)
                    check(batch.floats[6] == when (state) { 6 -> 5f; 7 -> 8f; else -> 9f })
                    if (state == 7) {
                        check(batch.count >= 13 && (1..12).all { batch.flags[it] == LumenQuadBatch.TEX_SOLID })
                        check(batch.floats[24] == 1f && batch.floats[25] == 205 / 255f && batch.floats[26] == 119 / 255f)
                    }
                }
                if (state == 7) warnings++
                if (fire) check(words[8] ushr 16 and 255 == 1 && words[9] / 64.0 == actor.x && words[11] < 0)
            }
            check(warnings == expected)
            return warnings
        }
        val open = trial(Int.MAX_VALUE, 18)
        val covered = trial(1, 30)
        val late = trial(18, 18)
        return "POLLENVEIL_JNI_PASS seed=541 vine=89,-20 actor=27 open=$open low=$covered late=$late shots=3 chime=0" +
            "\n" + FalseScentJourney.verify(rt) + "\n" + ButtonwoodJourney.verify(rt, arrive)
    }
}
