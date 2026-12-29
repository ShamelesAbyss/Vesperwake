// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The first copper came from Whalefall. Open the adjacent seam, refill
 * the floor, and buy Twin Knives before branching into the same patrol. */
internal object CrosscutJourney {
    private const val BENCH = 1 shl 11
    private const val KNIVES = 1 shl 13

    fun verify(rt: EidolithNativeRuntime, earned: ByteArray): String {
        val pose = DoubleArray(3)
        val stock = IntArray(6)
        val ore = IntArray(4)
        val meta = LongArray(4)
        val words = IntArray(640)
        val reply = IntArray(28)
        var sid = 0L
        fun page(n: Int = 5) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        fun field() = IntArray(28).also {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0 && it[14] == 0)
        }
        fun slash(aim: Int, revision: Int = field()[10]) = rt.waterRoad(sid, revision, 258, aim, reply)
        fun frame() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), field()))
        fun step(axis: Double = 0.0) = check(rt.worldStepTick(axis, false, pose, meta) >= 0)
        fun save() = checkNotNull(rt.worldEncode())
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(save()))
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            check(rt.readLeviathanFrame(words) == 8 && words[0] == 0x4c455631)
            check((1..7).all { words[it] == 0 } && page(96).slice(25..27).all { it == 0 })
        }
        fun use(verb: Int) {
            val p = page()
            check((3..6).any { p[it] == verb } && rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
            check(rt.waterRoad(sid, p[1], verb, 0, reply) == 0)
        }
        fun mine(x: Int, y: Int) {
            repeat(64) {
                step()
                when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                    2 -> Unit
                    3 -> return
                    else -> error("Crosscut mine $x,$y returned $result")
                }
            }
            error("Unfinished cut $x,$y")
        }
        fun paid() {
            val kit = page()
            check(kit[8] == 6 && kit[16] == BENCH + KNIVES && kit[17] == KNIVES && kit[21] == 14)
            check(stock.contentEquals(intArrayOf(0, 1, 16, 6, 1, 0)))
            check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(1, 0, 0, 0)))
            check(rt.worldTile(-11, 44) == 3 && rt.worldTile(-11, 45) == 3)
        }

        open(earned)
        check(page()[8] == 8 && stock[3] == 8 && page()[16] == 0)
        repeat(11) { use(211) }
        check(page()[15] == 12)
        use(212)
        repeat(2) { use(211) }
        val short = page()
        check(short.slice(13..16) == listOf(1, 2, 14, BENCH) && short[25] == 5)
        check(rt.waterRoad(sid, short[1], 212, 0, reply) == 0)
        mine(-18, 43)
        repeat(36) { step(1.0) }
        mine(-11, 44)
        mine(-11, 45)
        check(rt.worldMineralState(ore) && ore[2] == 2)
        for (y in 45 downTo 44) {
            step()
            check(rt.worldPlace(sid, meta[0], -11, y, 3) == 0)
        }
        repeat(36) { step(-1.0) }
        use(212)
        use(213)
        val fitted = save()

        fun witness(word: Int, live: LeviathanScene, moving: Boolean = false) {
            val action = page(96)
            check(action[25] == word && action[26] == 0 && action[27] == 0) {
                "Crosscut at ${meta[0]} expected $word, saw ${action.slice(25..27)}"
            }
            val gear = page()
            val kit = RootsPanel(0, gear, IntArray(0), IntArray(0), worn = gear[17],
                guarding = action[17], castX = action[25], castY = action[26], castWord = action[27])
            val base = TrailPose.choose(kit, meta[2] and 1L != 0L, false, moving, meta[0], true, live, field())
            val clip = Crosscut.stance(base, kit, live, true)
            if (word == 0) check(clip == base && !clip.crosscut)
            else if (kotlin.math.abs(word) in 1301..1303) check(clip == when (live.recovery) {
                3 -> TrailPose.CROSS_1
                2 -> TrailPose.CROSS_3
                1 -> TrailPose.CROSS_5
                else -> error("Reprise recovery ${live.recovery}")
            })
            else check(clip.crossStep == 6 - live.recovery)
            check(Crosscut.stance(base, kit, live, false) == base)
        }
        data class Third(val age: Int, val y: Int, val recovery: Int)
        fun trial(side: Int, first: Int, second: Int, gap: Int, finish: Boolean, hp: Int, third: Third? = null) {
            open(fitted)
            paid()
            val start = meta[0]
            val target = if (side < 0) 1 else 0
            fun aim(y: Int) = (side * 100 shl 16) or (y and 65535)
            check(slash(65536 - 100) == 1) // Upward miss wakes both hunters.
            val awake = frame()
            check(awake.contacts == 0 && awake.recovery == 6)
            witness(0, awake)
            repeat(11) { step() }
            repeat(18) { step(side.toDouble()) }
            val before = frame()
            val hunter = checkNotNull(before.patrol(target))
            check(hunter.hp == 40 && hunter.state == 7 && (hunter.x - pose[0]) * side in 1.6..1.9)
            check(meta[0] == start + 29 && before.recovery == 0)
            val stale = field()[10]
            fun observe(left: Int, hits: Int, health: Int, tag: Int) {
                val live = frame()
                check(meta[2] and 1L != 0L && live.contacts == hits && live.recovery == left)
                check(live.blocks == 0 && live.riposte == 0)
                check(checkNotNull(live.patrol(target)).hp == health && checkNotNull(live.patrol(1 - target)).hp == 40)
                witness(if (left == 0 || tag == 0) 0 else side * (tag + left), live, meta[0] == start + 29)
            }
            check(slash(aim(first)) == 1)
            repeat(gap) { elapsed ->
                observe((6 - elapsed).coerceAtLeast(0), 1, 28, 300)
                if (elapsed < 6) check(slash(aim(second)) == 0)
                step()
            }
            observe(0, 1, 28, 0)
            check(meta[0] == start + 29 + gap && slash(aim(second), stale) == 0)
            check(slash(aim(second)) == 1)
            val contact = if (finish) save() else null
            val tag = when {
                finish -> 400
                kotlin.math.abs(second) > 50 -> 0
                else -> 300
            }
            for (left in 6 downTo 1) {
                observe(left, 2, hp, tag)
                check(slash(aim(first)) == 0)
                // Close the distance opened by the second shove.
                step(if ((finish || third != null) && left > 2) side.toDouble() else 0.0)
            }
            observe(0, 2, hp, 0)
            if (third != null) {
                // The same four-HP target must still be in reach. A late
                // finish must actually kill it too, ruling out a mere miss.
                repeat(third.age - 6) { step() }
                observe(0, 2, 4, 0)
                check(meta[0] == start + 29 + gap + third.age)
                check(slash(aim(third.y), stale) == 0 && slash(aim(third.y)) == 1)
                val killed = save()
                val tagAfter = if (third.recovery == 3) 1300 else 300
                for (left in third.recovery downTo 0) {
                    val live = frame()
                    check(live.contacts == 3 && live.recovery == left && words[3] == 1) {
                        "Reprise side=$side third=$third left=$left ${words.take(8)}"
                    }
                    check(checkNotNull(live.patrol(0)).let { it.hp == 40 && (it.x - pose[0]) * side < 0 })
                    check(live.blocks == 0 && live.riposte == 0)
                    witness(if (left == 0) 0 else side * (tagAfter + left), live)
                    if (left > 0) {
                        check(slash(aim(0)) == 0)
                        step()
                    }
                }
                check(meta[0] == start + 29 + gap + third.age + third.recovery)
                // A fresh command is needed. It cannot chain a second bonus.
                check(slash(aim(0)) == 1)
                val next = frame()
                check(next.contacts == 3 && next.recovery == 6)
                witness(side * 306, next)
                open(killed)
                paid()
                return
            }
            if (contact != null) {
                // The off-hand hit consumed the pair. An immediate third
                // cut can finish the same hunter, but starts a fresh stroke.
                check(slash(aim(first)) == 1)
                val diagonal = frame()
                check(diagonal.contacts == 3 && diagonal.recovery == 6 && words[3] == 1) {
                    "Third cut side=$side gap=$gap ${words.take(8)}"
                }
                check(checkNotNull(diagonal.patrol(0)).let { it.hp == 40 && (it.x - pose[0]) * side < 0 })
                witness(side * 306, diagonal)
                open(contact)
                paid()
                check(meta[0] == start + 29 + gap)
            }
        }

        for (side in intArrayOf(-1, 1)) {
            trial(side, -16, 16, 6, true, 4)
            trial(side, -16, -16, 6, false, 16)
        }
        trial(-1, 16, -16, 12, true, 4)
        trial(-1, 16, -16, 13, false, 16)
        trial(-1, -16, 9, 6, false, 16) // Inside the thumb dead band.
        trial(-1, -16, 51, 6, false, 16) // Still a hit, too steep for a knife cue.
        trial(-1, -16, -16, 8, false, 4) // A normal critical is not a Crosscut.
        for (side in intArrayOf(-1, 1)) {
            trial(side, -16, 16, 6, true, 4, Third(6, 0, 3))
            trial(side, -16, 16, 6, true, 4, Third(12, 0, 3))
            trial(side, -16, 16, 6, true, 4, Third(13, 0, 6))
        }
        trial(1, -16, 16, 6, true, 4, Third(6, 9, 3))
        trial(1, -16, 16, 6, true, 4, Third(6, 10, 6))
        trial(-1, -16, -16, 8, false, 4, Third(6, 0, 6))
        open(fitted)
        check(rt.worldStepTick(0.0, true, pose, meta) >= 0 && meta[2] and 1L == 0L)
        check(slash((100 shl 16) or 16) == 1)
        val air = frame()
        check(air.contacts == 0 && air.recovery == 6)
        witness(0, air)
        open(earned)
        return "CROSSCUT_JNI_PASS seed=142 knives=14 copper=2 sides=2 hits=2 hp=4 ordinary=16 recovery=6 stale=0 cold=1" +
            "\nREPRISE_JNI_PASS seed=142 knives=14 sides=2 hp=4,0 window=6,12 late=13 aim=0,9,10 recovery=3,6 next=3"
    }
}
