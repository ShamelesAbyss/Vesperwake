// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.GroveWindow

/** Two wild Bellcaps beyond Whalefall. A lamp outside the pair is four
 * columns from the far root. Both walkable rows in between must stay clear. */
internal object LacewingJourney {
    private const val WEST = -22
    private const val EAST = -19
    private const val LIGHT = 1 shl 18
    private const val SPENT = 1 shl 19
    private const val LEFT = 1 shl 20
    private const val RELAY = (1 shl 22) or LIGHT

    fun verify(rt: EidolithNativeRuntime, litBytes: ByteArray): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val reply = IntArray(28)
        val window = GroveWindow()
        var sid = 0L
        fun save() = checkNotNull(rt.worldEncode())
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(save()))
        }
        fun page(n: Int = 1) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        fun step(axis: Double = 0.0) = check(rt.worldStepTick(axis, false, pose, meta) >= 0)
        fun walk(ticks: Int, axis: Double) {
            repeat(ticks) { step(axis) }
            check(meta[2] and 1L != 0L && pose[1] in 43.27..43.28)
        }
        fun place(x: Int, y: Int, tile: Int) {
            step()
            check(rt.worldPlace(sid, meta[0], x, y, tile) == 0 && rt.worldTile(x, y) == tile)
        }
        fun mine(x: Int, y: Int) {
            repeat(64) {
                step()
                when (val code = rt.worldWorkMine(sid, meta[0], x, y)) {
                    2 -> Unit
                    3 -> return
                    else -> error("Lacewing mine $x,$y returned $code")
                }
            }
            error("Unfinished cut $x,$y")
        }
        fun inventory(moss: Int, lumen: Int, wear: Int) {
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            check(stock.contentEquals(intArrayOf(0, moss, 16, 8, lumen, 0)))
            check(page()[24] == wear && page()[8] == 0 && page()[25] == 0)
        }
        fun strip() = checkNotNull(window.read(sid, -34, 30, page(96)) { n, dst, offset ->
            page(n).copyInto(dst, offset)
            true
        })
        fun tree(x: Int, flags: Int, stage: Int = 2, hp: Int = 3): Int {
            val trees = strip()
            val index = (trees.indices step 7).single { trees[it] == x }
            val id = if (x == WEST) 16088 else 56620
            val key = id or (1 shl 16) or flags
            check(trees.slice(index..index + 4) == listOf(x, 44, stage, 15, hp))
            check(trees[index + 6] == key) { "Bellcap $x expected $key, saw ${trees[index + 6]}" }
            return key
        }
        fun select(x: Int, flags: Int) = page().also { p ->
            val key = tree(x, flags)
            check(p[15] == x && p[16] == 44 && p[22] == (key and 65535))
            check((3..6).any { p[it] == 131 } == (flags and LIGHT != 0))
            val panel = RootsPanel(1, p, strip(), IntArray(0))
            check(panel.spore == key)
            if (flags and RELAY == RELAY) {
                val side = if (x == WEST) "east" else "west"
                check(panel.status == "Lacewing from $side. Prune for 2 moss and 1 Lumen.")
                val batch = LumenQuadBatch(64, 2).apply { artReady = true }
                panel.canopy(batch, 384f, 384f, x + .5, 44.0, 28f, meta[0])
                val cell = (0 until batch.count).single { batch.floats[it * 16] == 384f }
                check(batch.floats[cell * 16 + 8].toInt() == key && batch.dropped == 0)
            } else check("Lacewing" !in panel.status)
        }
        fun reject(p: IntArray) = check(rt.waterRoad(sid, p[1], 131, 0, reply) == 0)
        fun use(p: IntArray, verb: Int = 131) {
            check((3..6).any { p[it] == verb } && rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
            reject(p)
        }

        open(litBytes)
        select(EAST, LIGHT)
        check(rt.worldTile(-18, 43) == 4)
        for (x in WEST..EAST) for (y in 42..43) check(rt.worldTile(x, y) == 0)
        walk(28, -1.0)
        check(pose[0] in -21.49..-21.47)
        select(WEST, RELAY)
        inventory(1, 0, 24)
        val lane = save()

        // Keep the same resident window while changing the passage. A
        // cached invitation must not collect through a wall or a dark lane.
        for (y in 42..43) {
            val old = select(WEST, RELAY)
            place(-20, y, 3)
            tree(EAST, LIGHT)
            reject(select(WEST, 0))
            reject(old)
            mine(-20, y)
            select(WEST, RELAY)
            inventory(1, 0, 24)
        }
        val old = select(WEST, RELAY)
        mine(-18, 43)
        reject(select(WEST, 0))
        reject(old)
        tree(EAST, 0)
        inventory(1, 1, 24)

        // Retrieve the original skull lamp, then put a light outside each
        // tree. Direct light wins until the east lamp is lifted again.
        walk(92, 1.0)
        mine(-8, 43)
        inventory(1, 2, 24)
        walk(64, -1.0)
        place(-18, 43, 4)
        walk(28, -1.0)
        val relay = select(WEST, RELAY)
        place(-23, 43, 4)
        reject(relay)
        select(WEST, LIGHT or LEFT)
        tree(EAST, LIGHT)
        mine(-18, 43)
        tree(EAST, RELAY or LEFT)
        walk(28, 1.0)
        use(select(EAST, RELAY or LEFT))
        inventory(3, 2, 23)
        tree(WEST, LIGHT or LEFT)
        tree(EAST, SPENT, 1, 0)

        // Even a single bite of the donor ends the connection.
        open(litBytes)
        use(select(EAST, LIGHT), 124)
        walk(28, -1.0)
        tree(EAST, SPENT, hp = 2)
        reject(select(WEST, 0))
        inventory(1, 0, 23)

        open(lane)
        use(select(WEST, RELAY))
        repeat(2) {
            inventory(3, 1, 23)
            tree(WEST, SPENT, 1, 0)
            tree(EAST, LIGHT)
            check(rt.worldTile(-18, 43) == 4)
            reject(page())
            if (it == 0) open(save())
        }
        // Wait beside the shoot. A regrown stem pays ordinary moss only.
        walk(10, 1.0)
        repeat(32 * 60 + 30) { step() }
        tree(WEST, SPENT)
        val regrown = page()
        check(regrown[15] == WEST)
        use(regrown)
        inventory(5, 1, 22)
        tree(WEST, SPENT, 1, 0)
        walk(18, 1.0)
        select(EAST, LIGHT)
        open(litBytes)
        inventory(1, 0, 24)
        select(EAST, LIGHT)
        tree(WEST, RELAY)
        return "LACEWING_JNI_PASS seed=142 donor=-19,44 receiver=-22,44 lanes=2 lamps=2 blocked=2 moss=2 lumen=1 replay=0 restore=1"
    }
}
