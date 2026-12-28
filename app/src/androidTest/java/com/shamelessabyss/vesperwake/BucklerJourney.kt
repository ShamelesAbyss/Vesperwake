// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Fork the Longpoint expedition in memory. Both defenders face the same
 * patrol, without adding a second world to the player's library. */
internal object BucklerJourney {
    fun verify(rt: EidolithNativeRuntime, spear: ByteArray): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val words = IntArray(640)
        val reply = IntArray(28)
        var sid = 0L

        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && rt.worldReadSnapshot(pose, stock, meta) == 0)
        }
        fun step() = check(rt.worldStepTick(0.0, false, pose, meta) >= 0)
        fun page(n: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        fun use(verb: Int) {
            val kit = page(5)
            check((3..6).any { kit[it] == verb })
            check(rt.waterRoad(sid, kit[1], verb, 0, reply) == 1)
        }
        fun field() = IntArray(28).also {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0 && it[14] == 0)
        }
        fun guard() = rt.waterRoad(sid, field()[10], 262, 0, reply)
        fun live() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), field()))
        fun timers(guard: Int, rest: Int) {
            val state = page(96)
            check(state[17] == guard && state[19] == rest) {
                "Buckler at ${meta[0]} expected $guard/$rest, got ${state[17]}/${state[19]}"
            }
        }

        open(spear)
        check(stock[2] == 2 && stock[3] == 0 && page(1)[8] == 10 && page(5)[17] == 1)
        check(rt.worldCraft(0, 1))
        check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock[2] == 0 && stock[3] == 1)
        repeat(5) { use(211) }
        check(page(5)[15] == 6)
        use(212)
        check(page(5)[16] == 33 && page(5)[17] == 1)
        use(213)
        check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock[3] == 0 && page(1)[8] == 8)
        val buckler = checkNotNull(rt.worldEncode())

        fun wake(bytes: ByteArray, worn: Int) {
            open(bytes)
            val kit = page(5)
            check(kit[17] == worn && kit[21] == 1 && kit[7] == 100)
            timers(0, 0)
            // Thrust straight up, clear of both hunters.
            check(rt.waterRoad(sid, field()[10], 258, 65536 - 100, reply) == 1)
        }

        // The shield shortens rest, never the amount of time protected.
        for (rest in intArrayOf(48, 36)) {
            if (rest == 48) wake(spear, 1) else wake(buckler, 33)
            repeat(64) { step() }
            check(guard() == 1 && guard() == 0)
            repeat(rest) { age ->
                timers((24 - age).coerceAtLeast(0), rest - age)
                if (age == rest - 1) check(guard() == 0)
                step()
            }
            timers(0, 0)
            check(guard() == 1)
            timers(24, rest)
        }

        // The first bolt arrives on step 65. Test both edges of the block
        // and parry windows against the same incoming shot.
        for (raise in intArrayOf(41, 42, 53, 54, 64)) {
            wake(buckler, 33)
            repeat(raise) { step() }
            check(guard() == 1)
            repeat(64 - raise) { step() }
            check(page(5)[7] == 100 && live().riposte == 0)
            step()
            val elapsed = 65 - raise
            timers(24 - elapsed, 36 - elapsed)
            val impact = live()
            check(page(5)[7] == if (raise == 41) 98 else 100)
            check(impact.riposte == if (raise >= 54) 90 else 0)
            check(impact.blocks == if (raise >= 54) 2 else 0)
        }

        // A live counter is no shield. The next bolt hurts on tick 138.
        repeat(90) { i ->
            step()
            check(live().riposte == 89 - i)
            check(page(5)[7] == if (66 + i < 138) 100 else 98)
        }
        open(checkNotNull(rt.worldEncode()))
        check(page(5)[17] == 33 && page(5)[7] == 98 && page(1)[8] == 8)
        timers(0, 0)
        return "BUCKLER_JNI_PASS seed=142 worn=33 guard=24 rest=48,36 hit=65 hp=98,100,100 " +
            "riposte=90,1,0 hurt=138"
    }
}
