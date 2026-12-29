// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Branch from the Whalefall copper and Sporelight timber. The east
 * hunter's lane is blocked until the player takes back the cave lamp. */
internal object SilkcutJourney {
    private const val BENCH = 1 shl 11
    private const val BLADE = 1 shl 12
    private const val UP = 65536 - 100

    fun verify(rt: EidolithNativeRuntime, earned: ByteArray): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val ore = IntArray(4)
        val reply = IntArray(28)
        val words = IntArray(640)
        var sid = 0L
        val ring = Silkcut.Ring()
        val muted = Silkcut.Ring()
        fun page(id: Int = 5) = IntArray(28).also {
            check(rt.waterRoad(sid, id, 0, RootsPanel.QUERY, it) == 0)
        }
        fun field() = IntArray(28).also {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0 && it[14] == 0)
        }
        fun act(verb: Int, aim: Int, revision: Int = field()[10]) =
            rt.waterRoad(sid, revision, verb, aim, reply)
        fun use(verb: Int) {
            val kit = page()
            check((3..6).any { kit[it] == verb } && act(verb, 0, kit[1]) == 1)
            check(act(verb, 0, kit[1]) == 0)
        }
        fun frame() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), field()))
        fun step(axis: Double = 0.0) = check(rt.worldStepTick(axis, false, pose, meta) >= 0)
        fun save() = checkNotNull(rt.worldEncode())
        fun witness(expected: Int) {
            val action = page(96)
            check(action[25] == expected && action[26] == 0 && action[27] == 0) {
                "Silkcut at ${meta[0]} expected $expected, got ${action.slice(25..27)}"
            }
            val gear = page()
            val kit = RootsPanel(0, gear, IntArray(0), IntArray(0), worn = gear[17],
                guarding = action[17], castX = action[25], castY = action[26], castWord = action[27])
            val wild = field()
            val live = LeviathanScene.decode(words, rt.readLeviathanFrame(words), wild)
            val base = TrailPose.choose(kit, meta[2] and 1L != 0L, false, false, meta[0], true, live, wild)
            val selected = Silkcut.stance(base, kit, live, true)
            val edge = kotlin.math.abs(expected)
            if (edge >= 1400) check(!Bellvault.reserved(action))
            val slot = when (edge) {
                0 -> base
                109 -> TrailPose.SILK_0
                108, 107 -> TrailPose.SILK_1
                106, 105 -> TrailPose.SILK_2
                104, 103 -> TrailPose.SILK_3
                102 -> TrailPose.SILK_4
                101 -> TrailPose.SILK_5
                in 204..206 -> TrailPose.SILK_6
                in 201..203 -> TrailPose.SILK_7
                1409 -> TrailPose.CROWN_0
                1408, 1407 -> TrailPose.CROWN_1
                1406, 1405 -> TrailPose.CROWN_2
                1404, 1403 -> TrailPose.CROWN_3
                1402 -> TrailPose.CROWN_4
                1401 -> TrailPose.CROWN_5
                in 1504..1506 -> TrailPose.CROWN_6
                in 1501..1503 -> TrailPose.CROWN_7
                else -> error("Unexpected Silkcut receipt $expected")
            }
            check(selected == slot && selected.silk == (edge in 1..999) && selected.crown == (edge >= 1000))
            check(Silkcut.stance(base, kit, live, false) == base)
            check(ring.hear(sid,kit,live,true) == (edge == 206 || edge == 1506))
            check(!ring.hear(sid,kit,live,true))
            check(!muted.hear(sid,kit,live,false) && !muted.hear(sid,kit,live,true))
        }
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(save()))
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            check(rt.readLeviathanFrame(words) == 8 && words.take(8).drop(1).all { it == 0 })
            witness(0)
        }
        fun gear(lumen: Int) {
            val kit = page()
            check(kit[16] == BENCH + BLADE && kit[17] == BLADE && kit[21] == 13 && kit[24] == 1)
            check(kit[8] == 5 && stock.contentEquals(intArrayOf(0, 1, 16, 7, lumen, 0)))
            check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(1, 0, 0, 0)))
        }

        open(earned)
        check(page()[8] == 8 && page()[16] == 0 && stock[3] == 8)
        check(rt.worldMineralState(ore) && ore[2] == 1)
        repeat(11) { use(211) }
        check(page()[15] == 12)
        use(212)
        check(page()[16] == BENCH && page()[8] == 6)
        use(211)
        check(page()[15] == 13)
        use(212)
        use(213)
        val west = save()
        open(west)
        gear(0)
        check(rt.worldTile(-18, 43) == 4)
        for (i in 1..64) {
            step()
            val code = rt.worldWorkMine(sid, meta[0], -18, 43)
            if (code == 3) break
            check(code == 2)
        }
        check(rt.worldTile(-18, 43) == 0)
        val east = save()

        fun trial(lead: Int, side: Int = -1, oblique: Boolean = false, guard: Boolean = false) {
            open(if (side < 0) west else east)
            gear(if (side < 0) 0 else 1)
            val start = meta[0]
            val impact = if (side < 0) 58 else 50
            val target = if (side < 0) 1 else 0
            val straight = (side * 100 shl 16) or 5
            val aim = if (oblique) (side * 70 shl 16) or 70 else straight
            val blade = lead in 1..5 && !oblique && !guard
            val turned = blade || guard
            val sign = if (oblique || guard) 0 else side
            check(act(258, UP) == 1 && frame().recovery == 9)
            witness(0)
            repeat(30) { step() }
            repeat(10) { step(side.toDouble()) }
            repeat(impact - lead - 40) { step() }
            val before = frame()
            check(meta[0] == start + impact - lead && meta[2] and 1L != 0L)
            check(before.contacts == 0 && before.recovery == 0 && before.riposte == 0)
            val hunter = checkNotNull(before.patrol(target))
            check(hunter.hp == 40 && (hunter.x - pose[0]) * side in 2.4..2.6)
            val count = if (side < 0) 1 else 2
            if (lead > 0) {
                check(words[1] == count && words[8] == (1 shl 16) + 7)
                check((words[9] / 64.0 - pose[0]) * side in 0.5..1.3 && words[11] * side < 0)
            } else check(words[1] == 0 && page()[7] == 98)
            if (guard) check(act(262, 0) == 1 && page(96)[17] == 24)
            val stale = field()[10]
            check(act(258, aim) == 1 && act(258, aim, stale) == 0)
            val slash = frame()
            check(slash.contacts == 1 && checkNotNull(slash.patrol(target)).hp in 1..22)
            check(slash.recovery == 9 && slash.riposte == 0)
            witness(sign * 109)
            repeat(lead) { elapsed ->
                check(act(258, straight) == 0)
                step()
                if (elapsed + 1 < lead) {
                    val live = frame()
                    check(live.recovery == 8 - elapsed && live.riposte == 0 && live.blocks == 0)
                    witness(sign * (108 - elapsed))
                }
            }
            val result = frame()
            check(meta[0] == start + impact && result.contacts == 1)
            check(page()[7] == (if (turned) 100 else 98) && result.blocks == (if (turned) 1 else 0))
            check(result.riposte == if (turned) 90 else 0)
            if (turned) {
                check(words[1] == count && words[8] == 7 && words[11] * side > 384)
                if (side > 0) check(words[14] == (1 shl 16) + 7) // Other hunter's shot is still dangerous.
            } else check(words[1] == 0)
            if (!blade) {
                // Guard returns the bolt but still pays full recovery.
                check(result.recovery == 9 - lead && act(258, straight) == 0)
                witness(sign * (109 - lead))
                return
            }
            check(result.recovery == 0 && act(258, straight, stale) == 0)
            witness(side * 206)
            val returned = save()
            if (lead == 1) {
                // A real six-tick flourish expires well before the counter.
                for (n in 1..6) {
                    step()
                    val idle = frame()
                    check(idle.riposte == 90 - n && idle.recovery == 0)
                    witness(if (n < 6) side * (206 - n) else 0)
                }
            } else {
                // Same clock tick. The old revision was refused above.
                check(act(258, straight) == 1)
                val follow = frame()
                check(follow.contacts == 2 && follow.blocks == 1 && follow.riposte == 0)
                check(words[3] == 1 && checkNotNull(follow.patrol(0)).let {
                    it.hp == 40 && (it.x - pose[0]) * side < 0
                })
                for (left in 9 downTo 1) {
                    check(frame().recovery == left && act(258, straight) == 0)
                    witness(side * (100 + left))
                    step()
                }
                check(frame().recovery == 0)
                witness(0)
            }
            open(returned)
            gear(if (side < 0) 0 else 1)
            check(page()[7] == 100)
        }

        for (lead in 1..5) trial(lead)
        trial(5, side = 1)
        trial(6) // one tick too early
        trial(0) // after the bolt lands
        trial(5, oblique = true)
        trial(5, guard = true)

        // Spend the full focus pool with real upward casts. Use the same
        // incoming bolt and recharge interval for all three blade angles.
        fun crown(side: Int, dx: Int, dy: Int, high: Boolean, returned: Boolean) {
            open(if (side < 0) west else east)
            gear(if (side < 0) 0 else 1)
            val start = meta[0]
            val impact = if (side < 0) 58 else 50
            val target = if (side < 0) 1 else 0
            repeat(3) {
                check(act(263, UP) == 1)
                step()
            }
            check(act(263, UP) == 0)
            repeat(27) { step() }
            repeat(10) { step(side.toDouble()) }
            repeat(impact - 45) { step() }
            val before = frame()
            check(before.contacts == 0 && before.blocks == 0 && before.patrol(target)?.hp == 40)
            // The three player projectiles remain live. Locate the incoming
            // hunter shot by faction and velocity, independent of its slot.
            val hostile = (1 shl 16) + 7
            fun shots() = (0 until words[1]).map { 8 + 6 * it }
            val bolt = shots().single { words[it] == hostile && words[it + 3] * side < 0 }
            check((words[bolt + 1] / 64.0 - pose[0]) * side in .5..1.3)
            val aim = (side * dx shl 16) or (dy and 65535)
            val stale = field()[10]
            check(act(258, aim) == 1 && act(258, aim, stale) == 0)
            val offset = if (high) 1300 else 0
            repeat(5) { age ->
                val live = frame()
                check(live.contacts == 1 && live.patrol(target)?.hp == 22)
                check(live.recovery == 9 - age && live.blocks == 0 && live.riposte == 0)
                witness(side * (offset + 109 - age))
                step()
            }
            val result = frame()
            check(meta[0] == start + impact && result.contacts == 1)
            check(page()[7] == if (returned) 100 else 98)
            check(result.blocks == if (returned) 1 else 0)
            check(result.riposte == if (returned) 90 else 0)
            check(result.recovery == if (returned) 0 else 4)
            check(shots().count { words[it] == hostile } == if (side > 0) 1 else 0)
            check(shots().count { words[it] == 7 && words[it + 3] * side > 384 } == result.blocks)
            for (age in 0..6) {
                if (age > 0) step()
                val cue = when {
                    returned && age < 6 -> offset + 206 - age
                    !returned && age < 4 -> offset + 104 - age
                    else -> 0
                }
                witness(side * cue)
            }
            // A rising return affords exactly one extra cast. Reading the
            // return animation repeatedly cannot award another one.
            val casts = if (high && returned) 2 else 1
            repeat(casts) {
                check(act(263, UP) == 1)
                step()
            }
            check(act(263, UP) == 0)
        }
        for (side in listOf(-1, 1)) {
            crown(side, 90, -45, high = false, returned = true)
            crown(side, 85, -52, high = true, returned = true)
            crown(side, 80, -60, high = true, returned = false)
        }
        open(earned)
        return "SILKCUT_JNI_PASS seed=142 sword=13 reflect=58 window=5 riposte=90 recovery=9 hurt=2 stale=0 cold=1\n" +
            "CROWNCUT_JNI_PASS seed=142 sword=13 sides=2 aim=85,-52 reflect=58,50 miss=80,-60 casts=1,2,1 riposte=90"
    }
}
