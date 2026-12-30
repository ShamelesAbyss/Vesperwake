// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID

/** Branch one Tiny save before and after spending real timber. The detached
 * JNI handle never opens a player's slots. WLF1 identifies the same home
 * regardless of whether its banner deer is the focus or a neighbour. */
internal object GrazerCrossingChecks {
    private const val WLF1 = 0x574c4631
    private const val GAP = -57
    private const val FLOOR = -6
    private const val SPRIG = -59
    private data class Pose(val x: Int, val y: Int, val intent: Int)

    fun verify(runner: Instrumentation): String {
        if (!BuildConfig.EIDOLITH_NATIVE) return ""
        val rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x2c2c2c2c2c2c2c2cL
            val pose = DoubleArray(3)
            val meta = LongArray(3)
            val reply = IntArray(28)
            val page = IntArray(28)
            var sid = 0L
            fun open(bytes: ByteArray) {
                val previous = sid
                sid = rt.worldDecode(bytes)
                check(sid > 0 && sid != previous && bytes.contentEquals(rt.worldEncode()))
            }
            fun idle(ticks: Int) = repeat(ticks) {
                check(rt.worldStepTick(0.0, false, pose, meta) >= 0)
            }
            fun grove(verb: Int) {
                for (wait in 0..120) {
                    check(rt.waterRoad(sid, 1, 0, RootsPanel.QUERY, page) == 0 && page[0] == RootsPanel.QUERY)
                    val slot = (3..6).firstOrNull { page[it] == verb }
                    if (slot != null) {
                        check(rt.waterRoad(sid, page[1], verb, slot + 3, reply) == 1)
                        return
                    }
                    idle(1)
                }
                error("Grove did not offer $verb on the crossing route")
            }
            fun window() = checkNotNull(BuildWindow.read { n ->
                IntArray(28).takeIf { rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0 }
            })
            fun board(op: Int, timber: Int) {
                val plan = window()
                val index = plan.index(GAP, FLOOR)
                check(plan.stock[6] == timber && plan.status(index, op) == 0)
                val rune = (op shl 10) or index
                check(rt.waterRoad(sid, plan.revision, BuildWindow.EDIT, rune, reply) == 1)
                check(rt.waterRoad(sid, plan.revision, BuildWindow.EDIT, rune, reply) == 0)
                check(rt.worldTile(GAP, FLOOR) == 0)
            }
            fun deer(): Pose {
                for (n in 1..4) {
                    check(rt.waterRoad(sid, n, 0, WLF1, page) == 0 && page[0] == WLF1)
                    for (i in 1 until page.size step 9) {
                        if (page[i] == 26 && page[i + 7] == -54 && page[i + 8] == FLOOR) {
                            return Pose(page[i + 1], page[i + 2], page[i + 4])
                        }
                    }
                }
                error("Missing eastern banner deer at tick ${meta[0]}")
            }

            open(checkNotNull(rt.forgeCreate(-29, UUID(id, id), 0, 1, null, IntArray(24))))
            for (verb in 120..123) grove(verb)
            repeat(3) {
                grove(124)
                idle(12)
            }
            grove(125)
            check(rt.worldTile(GAP, FLOOR) == 1 && rt.worldWorkMine(sid, 1, GAP, FLOOR) == 3)
            val bank = checkNotNull(rt.worldEncode())
            board(BuildWindow.PLATFORM, 10)
            val bridge = checkNotNull(rt.worldEncode())

            open(bank)
            idle(3) // The spawn zone recruits before its eastern neighbour.
            repeat(99) {
                idle(3)
                check(Math.floorDiv(deer().x, 16) > GAP)
            }

            open(bridge)
            check(window().stock[6] == 9)
            var crossed = false
            idle(3)
            repeat(99) {
                idle(3)
                val animal = deer()
                if (Math.floorDiv(animal.x, 16) == GAP) {
                    check(animal.y == FLOOR * 16 - 8 && animal.intent == 1)
                    crossed = true
                }
            }
            check(crossed && deer() == Pose(SPRIG * 16 + 8, FLOOR * 16 - 8, 11))

            // Reclaim the same plank underfoot. Follow the short fall and
            // verify the returned timber and missing deck after a new decode.
            open(bridge)
            idle(3)
            for (beat in 2..80) {
                idle(3)
                val animal = deer()
                if (Math.floorDiv(animal.x, 16) != GAP) continue
                check(animal.y == FLOOR * 16 - 8)
                board(BuildWindow.RECLAIM, 9)
                idle(9)
                check(deer() == Pose(animal.x, FLOOR * 16 + 8, 3))
                open(checkNotNull(rt.worldEncode()))
                val empty = window()
                check(empty.stock[6] == 10 && empty.status(empty.index(GAP, FLOOR), BuildWindow.PLATFORM) == 0)
                return "GRAZER_CROSSING_JNI_PASS seed=-29 home=-54 gap=-57 sprig=-59 timber=10,9,10 drop=1"
            }
            error("Banner deer never reached the restored plank")
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
