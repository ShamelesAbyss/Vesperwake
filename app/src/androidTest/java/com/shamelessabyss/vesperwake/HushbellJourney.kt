// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Use the Bell Staff earned in Spindle's private fork. Compare the same
 * two hostile shots before and after a paid upward primary at the cabin. */
internal object HushbellJourney {
    private const val UP = 65536 - 100

    private enum class Trial(val at: Int = 58, val mask: Int = 0, val move: Int = 0,
                             val dx: Int = 0, val dy: Int = -100) {
        BOTH(mask = 3), FIRST(41, 3), LAST(64, 3), WEST(44, 1, -1), EAST(44, 2, 1),
        EDGE(mask = 3, dx = 20, dy = -95), DISTANT(40), WIDE(dx = 21, dy = -95),
        SHALLOW(dy = -94), SKILL, GUARD, SPENT
    }

    fun verify(rt: EidolithNativeRuntime, home: ByteArray): String {
        val pose = DoubleArray(3)
        val stock = IntArray(6)
        val meta = LongArray(4)
        val words = IntArray(640)
        val out = IntArray(28)
        var sid = 0L
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
        }
        fun page(n: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        fun field() = IntArray(28).also {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0 && it[12] == 67 && it[14] == 0)
        }
        fun act(verb: Int, aim: Int) = rt.waterRoad(sid, field()[10], verb, aim, out)
        fun live() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), field()))
        fun step(axis: Double = 0.0) = check(rt.worldStepTick(axis, false, pose, meta) >= 0)
        fun status(focus: Int, bell: Int = 0) {
            val p = page(96)
            check(p[24] == (6 shl 8) + focus && p[25] == bell && p[26] == 0 && p[27] == 0) {
                "Hushbell tick=${meta[0]} expected focus=$focus bell=$bell got ${p.slice(24..27)}"
            }
        }
        fun shots() = 8 until 8 + 6 * words[1] step 6
        fun bolts() = shots().filter { words[it] ushr 16 == 1 }.map { words.slice(it..it + 5) }

        for (trial in Trial.entries) {
            open(home)
            val kit = page(5)
            check(kit[7] == 100 && kit[21] == 28 && kit[17].hasKit(28) && kit[23] == 4)
            check(abs(pose[0] - 238.5) < .03 && page(127)[0] == 0)
            status(120)
            check(act(258, UP) == 1)
            status(60)
            for (n in 1..trial.at) {
                step(if (n in 35..42) trial.move.toDouble() else 0.0)
                if (trial == Trial.SPENT && n == 14) check(act(258, UP) == 1)
            }
            check(meta[2] and 5L == 5L && page(96)[17] == 0)
            if (trial == Trial.GUARD) check(act(262, 0) == 1 && page(96)[17] == 24)
            val spent = trial == Trial.SPENT
            val charge = if (spent) 58 else minOf(120, 60 + trial.at)
            status(charge)
            val before = live()
            check(before.recovery == 0 && before.riposte == 0 && before.contacts == 0)
            check(before.patrol(0)?.species == 25 && before.patrol(1)?.species == 29)
            val incoming = bolts()
            check(incoming.size == 2 && words[1] == 2 && words[2] == 0 && words[3] == 2)
            // Identify the side from the live shot, independent of pool slot.
            fun side(shot: List<Int>) = if (shot[1] < pose[0] * 64) 1 else 2
            check(incoming.map(::side).toSet() == setOf(1, 2))
            for (shot in incoming) {
                val dx = shot[1] - pose[0] * 64
                val near = trial != Trial.DISTANT && (trial.move == 0 || dx * trial.move > 0)
                check(shot[0] == 0x10007 && dx * shot[3] < 0 && abs(shot[2] - pose[1] * 64) < 74)
                check((abs(dx) <= 192) == near) { "Hushbell $trial dx64=$dx" }
            }
            val aim = (trial.dx shl 16) or (trial.dy and 65535)
            val verb = if (trial == Trial.SKILL) 263 else 258
            check(act(verb, aim) == if (spent) 0 else 1)
            check(act(verb, aim) == 0)
            val release = live()
            val remaining = incoming.filter { trial.mask and side(it) == 0 }
            check(bolts() == remaining) { "Hushbell $trial survivors=${bolts()}" }
            val fan = shots().filter { words[it] ushr 16 == 0 }
            check(fan.size == (if (spent) 0 else 3) && words[1] == remaining.size + fan.size)
            check(fan.all { words[it] and 255 == 3 && words[it + 4] < 0 })
            check(release.contacts == 0 && release.blocks == 0 && release.riposte == 0)
            val at = meta[0]
            val saved = if (trial == Trial.BOTH) checkNotNull(rt.worldEncode()) else null
            val hit = when {
                trial.move != 0 -> 74 // The distant bolt keeps travelling after the near one is silenced.
                trial.mask == 0 && trial != Trial.GUARD -> 65
                else -> Int.MAX_VALUE
            }
            for (age in 0..maxOf(14, minOf(hit, 74) - trial.at)) {
                if (age > 0) step()
                val scene = live()
                val left = if (spent) 0 else maxOf(14 - age, 0)
                val signal = if (trial.mask > 0 && left > 0) 1700 + 20 * trial.mask + left else 0
                check(meta[0] == at + age && scene.recovery == left)
                status(charge - (if (spent) 0 else 60) + age, signal)
                val elapsed = trial.at + age
                if (elapsed == hit || elapsed == hit - 1 || elapsed == 65 || age == 14) {
                    check(page(5)[7] == if (elapsed < hit) 100 else 99)
                }
                if (trial == Trial.GUARD) {
                    if (elapsed == 65) check(scene.blocks == 2 && scene.riposte == 90)
                } else {
                    check(scene.blocks == 0 && scene.riposte == 0 && scene.contacts == 0)
                    check(scene.patrol(0)?.hp == 40 && scene.patrol(1)?.hp == 40)
                    check(bolts().size == if (elapsed < hit) remaining.size else 0)
                }
            }
            if (saved != null) {
                val pack = stock.copyOf()
                open(saved)
                check(meta[0] == at && stock.contentEquals(pack) && page(5)[17] == kit[17])
                check(page(96)[25] == 0 && rt.readLeviathanFrame(words) == 8)
                check(words[1] == 0 && words[3] == 0 && words[5] ushr 8 == 0)
            }
        }
        return "HUSHBELL_JNI_PASS seed=1963716225 staff=28 entry=41 release=58 mask=1,2,3 " +
            "focus=118,58 fan=3 rec=14 hp=100,99 reopen=1"
    }
}
