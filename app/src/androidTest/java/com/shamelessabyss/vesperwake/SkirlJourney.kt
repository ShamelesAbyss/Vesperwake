// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Return through an incoming bolt on Fletching's actual Yew and six fire arrows.
 * The first shot is still overhead throughout the counter. Check the new shaft. */
internal object SkirlJourney {
    private enum class Trial(val impact: Int, val side: Int = 1, val age: Int = 7,
                             val tilt: Int = 0, val fast: Boolean = false) {
        EAST(2, fast = true), WEST(2, -1, fast = true),
        ANGLED(2, -1, 8, 10, true), NINTH(2, age = 9, fast = true), LAST(1, age = 10, fast = true),
        EARLY(4), PROTECTED(4, age = 6), LATE(2, age = 11), WIDE(3, tilt = -20),
        REVERSE(0), PIT(5)
    }

    fun verify(runner: Instrumentation, atForge: ByteArray): String {
        var rt = EidolithNativeRuntime()
        var sid = 0L
        val p = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val words = IntArray(640)
        val out = IntArray(28)
        fun open(save: ByteArray) {
            sid = rt.worldDecode(save)
            check(sid > 0 && rt.worldReadSnapshot(p, stock, meta) == 0)
        }
        fun field() = IntArray(28).also {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0 && it[14] == 0)
        }
        fun gear(arrows: Int, hp: Int = 100) {
            check(rt.waterRoad(sid, 5, 0, RootsPanel.QUERY, out) == 0)
            check(out[7] == hp && out[17] == 6 && out[18] == arrows && out[21] == 2 && out[22] == 3)
        }
        fun signal(expected: Int) {
            check(rt.waterRoad(sid, 96, 0, RootsPanel.QUERY, out) == 0)
            check(out[25] == expected && out[26] == 0 && out[27] == 0) {
                "Skirl at ${meta[0]} received ${out[25]}, expected $expected"
            }
        }
        fun live() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), field()))
        fun act(verb: Int, aim: Int) = rt.waterRoad(sid, field()[10], verb, aim, out)
        fun step() = check(rt.worldStepTick(0.0, false, p, meta) >= 0)

        try {
            check(rt.start())
            for (trial in Trial.entries) {
                open(atForge)
                gear(6)
                val side = trial.side
                val launch = if (trial == Trial.EARLY) 58 else 64
                val start = p[0]
                check(start == 52.5 && stock[2] == 2 && rt.worldTile(53, 2) == 0)
                // Rebuild the east footing excavated for the bow with one paid earth.
                // Leaving that hole open interrupts the dodge even after a real crossing.
                step()
                if (trial != Trial.PIT) {
                    check(rt.worldPlace(sid, meta[0], 53, 2, 2) == 0 && rt.worldTile(53, 2) == 2)
                    check(rt.worldReadSnapshot(p, stock, meta) == 0 && stock[2] == 1)
                }
                val wake = meta[0]
                check(act(258, 65536 - 100) == 1)
                gear(5)
                repeat(launch) { step() }
                check(act(267, side) == 1 && act(267, -side) == 0)
                for (age in 0..trial.age) {
                    if (age > 0) step()
                    val scene = live()
                    check(scene.recovery == 0 && scene.contacts == 0 && scene.blocks == 0 && scene.riposte == 0)
                    check(words[1] == 3 && words[2] == 0 && words[3] == 2)
                    if (age <= 3) {
                        // LEV1 orders the overhead fire arrow, east bolt and west bolt.
                        val bolt = if (side > 0) 14 else 20
                        check(scene.evading && scene.evadeDirection == side)
                        check(words[bolt] ushr 16 == 1 && words[bolt + 3] * side < 0)
                        val ahead = (words[bolt + 1] / 64.0 - p[0]) * side > 0
                        check(ahead == (trial == Trial.EARLY || age < 2))
                    }
                }
                val tick = meta[0]
                check(tick == wake + launch + trial.age)
                check((meta[2] and 1L != 0L) == (trial != Trial.PIT))
                val before = live()
                check(before.evading == (trial == Trial.PROTECTED))
                check(before.patrol(0)?.hp == 40 && before.patrol(1)?.hp == 40)
                signal(0)
                val flying = words.slice(8..25)
                val dx = if (trial == Trial.REVERSE) -100 else side * 100
                val aim = (dx shl 16) or (trial.tilt and 65535)
                check(act(258, aim) == 1 && act(258, aim) == 0)
                gear(4)
                val release = live()
                check(release.recovery == 11 && release.contacts == 0 && words[1] == 4)
                signal(if (trial.fast) side * 1611 else 0)
                check(words.slice(8..25) == flying && words[26] == words[8] && words[26] == 0x104)
                check(abs(words[27] - p[0] * 64) <= .51 && abs(words[28] - p[1] * 64) <= .51)
                val scale = 64 * (if (trial.fast) 30.4 else 19.2) / hypot(dx.toDouble(), trial.tilt.toDouble())
                check(words[29] == (dx * scale).roundToInt() && words[30] == (trial.tilt * scale).roundToInt()) {
                    "Skirl $trial velocity=${words[29]},${words[30]} at $tick"
                }
                val saved = if (trial == Trial.EAST || trial == Trial.WEST) checkNotNull(rt.worldEncode()) else null
                val position = p.copyOf()
                for (age in 1..11) {
                    step()
                    val scene = live()
                    check(scene.recovery == 11 - age && scene.blocks == 0 && scene.riposte == 0)
                    signal(if (trial.fast && age < 11) side * (1611 - age) else 0)
                    // Existing fire impact and burst remove one hunter. The other
                    // keeps all 40 HP. Its bolt catches a late archer on dodge tick 22.
                    val hit = trial.impact != 0 && age >= trial.impact
                    check(scene.contacts == (if (hit) 2 else 0)) { "Skirl $trial impact at +$age" }
                    val caught = trial == Trial.LATE && age == 11
                    check(words[14] ushr 16 == 1 && (caught || words[20] ushr 16 == 1))
                    if (hit) {
                        val flank = checkNotNull(scene.patrol(0))
                        check(words[1] == (if (caught) 2 else 3))
                        check(flank.count == 1 && flank.hp == 40 && (flank.x - start) * side < 0)
                    } else {
                        check(words[1] == 4 && scene.patrol(0)?.hp == 40 && scene.patrol(1)?.hp == 40)
                    }
                }
                gear(4, if (trial == Trial.LATE) 98 else 100)
                if (saved != null) {
                    runner.runOnMainSync { rt.close() }
                    rt = EidolithNativeRuntime()
                    check(rt.start())
                    open(saved)
                    check(saved.contentEquals(rt.worldEncode()) && meta[0] == tick && p.contentEquals(position))
                    check(stock[2] == 1 && rt.worldTile(53, 2) == 2)
                    gear(4)
                    signal(0)
                    check(rt.readLeviathanFrame(words) == 8 && words[1] == 0 && words[3] == 0 && words[5] ushr 8 == 0)
                }
            }
            return "SKIRL_JNI_PASS seed=142 arrow=6,5,4 dodge=64 crossing=2 window=7,8,9,10 " +
                "vx64=1946,-1946 impact=2 recovery=11 flank=40 negatives=6 cold=2"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
