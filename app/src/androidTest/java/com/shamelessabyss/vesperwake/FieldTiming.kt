// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Replay the earned Tiny 142 kit in the detached Fletching runtime.
 * Hold a single published LEV1 sample across each group of simulation ticks. */
internal object FieldTiming {
    fun verify(rt: EidolithNativeRuntime, forge: ByteArray): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val words = IntArray(640)
        val reply = IntArray(28)
        val wild = IntArray(28)
        var sid = 0L

        fun step() = check(rt.worldStepTick(0.0, false, pose, meta) >= 0)
        fun revision(): Int {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, wild) == 0 && wild[14] == 0)
            return wild[10]
        }
        fun act(verb: Int, vector: Int) = rt.waterRoad(sid, revision(), verb, vector, reply) == 1
        fun live(): LeviathanScene {
            revision()
            return checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), wild))
        }
        fun stock(index: Int): Int {
            check(rt.waterRoad(sid, 5, 0, RootsPanel.QUERY, reply) == 0)
            return reply[index]
        }
        fun wake() {
            sid = rt.worldDecode(forge)
            check(sid > 0 && stock(18) == 6)
            check(act(258, 65536 - 100) && live().recovery == 11 && stock(18) == 5)
        }

        for (remaining in intArrayOf(2, 4, 6, 7)) {
            wake()
            repeat(11 - remaining) { step() }
            val issued = meta[0]
            val window = StrikeWindow(issued, sid, 1, meta[1], live().recovery)
            var reads = 0
            var shots = 0
            var queued = true
            while (queued) {
                val shownAt = meta[0]
                val shown = live().recovery
                // Drain up to four ticks before another frame is published.
                repeat(4) {
                    if (!queued) return@repeat
                    val left = window.recoveryBeforeStep(meta[0], shownAt, shown) {
                        reads++
                        live().recovery
                    }
                    step()
                    check(window.valid(meta[0], sid, 1 + shots, meta[1]))
                    queued = window.waitForRecovery(meta[0], left)
                    if (!queued && left <= 1) {
                        check(meta[0] - issued == remaining.toLong())
                        check(act(258, 65536 - 100))
                        shots++
                        check(!window.valid(meta[0], sid, 1 + shots, meta[1]))
                    }
                }
            }
            if (remaining == 7) {
                check(shots == 0 && reads == 0 && stock(18) == 5)
            } else {
                check(shots == 1 && reads == remaining - (remaining + 3) / 4)
                check(stock(18) == 4 && live().recovery == 11)
            }
        }

        // The first enemy bolt hits on tick 65. Give one edge to the
        // shield on that tick and compare against the same unguarded run.
        for (raise in listOf(false, true)) {
            wake()
            repeat(64) { step() }
            check(stock(7) == 100 && live().riposte == 0)
            if (raise) check(act(262, 0))
            step()
            check(stock(7) == if (raise) 100 else 98)
            check(live().riposte == if (raise) 90 else 0)
        }
        return "FIELD_TIMING_JNI_PASS buffered=2,4,6 rejected=7 guard=65 hp=98,100"
    }
}
