// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Climb out with the quarry's last copper. Compare a Windlass pair,
 * both sides of the jump apex and a real last arrow after five skills. */
internal object RainpinJourney {
    fun verify(runner: Instrumentation, surface: ByteArray): String {
        var rt = EidolithNativeRuntime()
        var sid = 0L
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val ore = IntArray(4)
        val out = IntArray(28)
        val words = IntArray(640)
        fun open(save: ByteArray) {
            sid = rt.worldDecode(save)
            check(sid > 0 && save.contentEquals(rt.worldEncode()))
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
        }
        fun page(n: Int) = IntArray(28).also {
            val query = if (n == 0) 0x574c4431 else RootsPanel.QUERY
            check(rt.waterRoad(sid, n, 0, query, it) == 0)
            if (n == 0) check(it[14] == 0)
        }
        fun craft(n: Int, verb: Int) {
            val view = page(n)
            if (n == 5) check((3..6).any { view[it] == verb })
            check(rt.waterRoad(sid, view[1], verb, 0, out) == 1)
        }
        fun gear(arrows: Int) {
            val g = page(5)
            check(g[7] == 100 && g[8] == 7 && g[17].hasKit(26) && g[21] == 26)
            check(g[18] == arrows && g[22] == (if (arrows == 0) 0 else 3))
            check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock[3] == 6)
            check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(2, 0, 0, 0)))
        }
        fun step(jump: Boolean = false) = check(rt.worldStepTick(0.0, jump, pose, meta) >= 0)
        fun act(verb: Int, aim: Int) = rt.waterRoad(sid, page(0)[10], verb, aim, out)
        fun live() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), page(0)))
        fun signal(expected: Int) {
            val a = page(96)
            check(a[25] == expected && a[26] == 0 && a[27] == 0) {
                "Rainpin tick ${meta[0]} expected $expected got ${a[25]}"
            }
        }
        fun cold(save: ByteArray, tick: Long, position: DoubleArray, arrows: Int) {
            runner.runOnMainSync { rt.close() }
            rt = EidolithNativeRuntime()
            check(rt.start())
            open(save)
            gear(arrows)
            check(meta[0] == tick && pose.contentEquals(position))
            signal(0)
            check(rt.readLeviathanFrame(words) == 8 && words[1] == 0 && words[3] == 0 && words[5] ushr 8 == 0)
        }

        try {
            check(rt.start())
            open(surface)
            check(pose[0] == 52.5 && stock[3] == 7 && page(5)[8] == 12)
            check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(2, 0, 1, 2)))
            for (n in intArrayOf(12, 26, 3)) {
                craft(7, 229 + n)
                craft(5, 212)
                if (n == 26) craft(5, 213)
            }
            gear(6)
            val earned = checkNotNull(rt.worldEncode())
            fun fire(age: Int, dx: Int, dy: Int, pin: Boolean, single: Boolean = false) {
                if (!single) open(earned)
                gear(if (single) 1 else 6)
                // Snapshot metadata holds inventory state. Contact comes
                // from a completed Rust motion tick, even on the ground.
                if (age == 0) step() else repeat(age) { step(it == 0) }
                check((meta[2] and 1L != 0L) == (age == 0)) { "Rainpin takeoff $age at ${meta[0]}" }
                signal(0)
                val aim = (dx shl 16) or (dy and 65535)
                check(rt.waterRoad(sid + 1, page(0)[10], 258, aim, out) != 1)
                check(act(258, aim) == 1 && act(258, aim) == 0)
                gear(if (single) 0 else 4)
                val side = if (dx < 0) -1 else 1
                val release = live()
                check(release.recovery == 18 && release.contacts == 0 && words[1] == if (single) 1 else 2)
                signal(if (pin) side * 1818 else 0)
                val velocity = 64 * (if (pin) 31.0 else 25.6)
                val spread = if (single) 0.0 else if (pin) .02 else .10
                // LEV1 rounds both components independently to 1/64 of a tile.
                for (i in 0 until words[1]) {
                    val off = 8 + i * 6
                    val angle = atan2(dy.toDouble(), dx.toDouble()) + (i - .5) * spread
                    check(words[off] == 0x104)
                    check(abs(words[off+1] - pose[0] * 64) < .51 && abs(words[off+2] - pose[1] * 64) < .51)
                    check(abs(words[off+3] - velocity * cos(angle)) < .51 &&
                        abs(words[off+4] - velocity * sin(angle)) < .51) {
                        "Rainpin $dx,$dy tick $age shaft $i velocity ${words[off+3]},${words[off+4]}"
                    }
                }
                if (!pin || age != 16 || abs(dx) != 90 || dy != 40) return
                val saved = checkNotNull(rt.worldEncode())
                val tick = meta[0]
                val position = pose.copyOf()
                val target = if (side > 0) 0 else 1
                for (i in 1..18) {
                    step()
                    val scene = live()
                    check(scene.recovery == 18 - i)
                    signal(if (i < 18) side * (1818 - i) else 0)
                    if (i <= 7) {
                        check(scene.patrol(target)?.hp == (if (i == 7) 4 else 40))
                        check(scene.patrol(1 - target)?.hp == 40)
                    } else {
                        val flank = checkNotNull(scene.patrol(0))
                        check(flank.count == 1 && flank.hp == 40 && (flank.x - pose[0]) * side < 0)
                    }
                }
                gear(4)
                if (side > 0) cold(saved, tick, position, 4)
            }
            for (side in intArrayOf(1, -1)) {
                for (age in intArrayOf(16, 0, 11, 12, 21, 22)) fire(age, side * 90, 40, age in 12..21)
                for (dy in intArrayOf(0, 14, 15, 85, 86)) fire(16, side * 52, dy, dy in 15..85)
                for (dx in 29..30) fire(16, side * dx, 85, dx == 30)
            }
            open(earned)
            repeat(5) {
                if (it > 0) step()
                check(act(263, 65536 - 100) == 1)
                gear(5 - it)
            }
            cold(checkNotNull(rt.worldEncode()), meta[0], pose.copyOf(), 1)
            fire(16, 90, 40, pin = false, single = true)
            return "RAINPIN_JNI_PASS seed=142 windlass=26 sides=2 ammo=6,4,1,0 window=12,21 " +
                "angle=15,85 speed=31,25.6 spread=0.02,0.10 recovery=18 cold=2"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
