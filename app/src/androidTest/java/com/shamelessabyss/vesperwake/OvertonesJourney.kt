// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Compare the same earned iron face bare, with moss, and with the Chime.
 * All rewinds and cold loads use ordinary in-memory expedition saves. */
internal object OvertonesJourney {
    fun verify(runner: Instrumentation): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            // A birthbound Nullbloom world offers Awaken Chime instead of a choice of blight.
            fun fresh(id: Long) = checkNotNull(rt.forgeBirth(142, UUID(id, id), 0, 1, null, IntArray(24), 1))
            val sibling = fresh(0x7070707070707071L)
            var sid = rt.worldDecode(fresh(0x7070707070707070L))
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val reply = IntArray(28)
            fun page(n: Int) = IntArray(28).also {
                val query = if (n == 0) 0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid, n, 0, query, it) == 0)
                if (n == 0) check(it[0] == query)
            }
            fun use(n: Int, verb: Int) {
                val p = page(n)
                check((3..6).any { p[it] == verb })
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
            }
            fun inventory(tier: Int, copper: Int, iron: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(ore))
                check(ore.contentEquals(intArrayOf(tier, 0, copper, iron))) { ore.contentToString() }
            }
            fun step(axis: Double = 0.0) {
                check(rt.worldStepTick(axis, false, pose, meta) >= 0)
            }
            fun row() = (pose[1] + .72).roundToInt()
            fun grounded() = meta[2] and 1L != 0L
            fun walk(column: Int) {
                repeat(256) {
                    val dx = column + .5 - pose[0]
                    if (abs(dx) < .01 && grounded()) return
                    step((dx / .11).coerceIn(-1.0, 1.0))
                }
                error("Overtones approach blocked at ${pose.contentToString()}")
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Overtones cut $x,$y returned $result at ${meta[0]}")
                    }
                }
                error("Overtones cut did not finish at $x,$y")
            }
            fun place(x: Int, y: Int, tile: Int) {
                step()
                check(rt.worldPlace(sid, meta[0], x, y, tile) == 0)
            }
            fun save() = checkNotNull(rt.worldEncode())
            var cold = 0
            var mossCold = 0
            fun reopen(bytes: ByteArray, verdigris: Boolean = false) {
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                if (verdigris) mossCold++ else cold++
            }

            // Work the grove and buy one lamp. Follow the indicated pit
            // down to its natural floor with one held cut per layer.
            repeat(30) { step() }
            inventory(0, 0, 0)
            check(stock.all { it == 0 })
            val spawn = floor(pose[0]).toInt()
            val pit = page(4)[21]
            check(pit == 42)
            val side = pit.compareTo(spawn)
            for (verb in 120..123) use(1, verb)
            walk(spawn + 4 * side)
            repeat(page(1)[19]) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            walk(spawn)
            use(3, 163)
            use(3, 164)
            cut(spawn - side, row())
            walk(pit)
            for (y in 2..13) {
                check(row() == y)
                cut(pit, y)
                var ticks = 0
                while (!grounded() || row() == y) {
                    check(++ticks <= 120)
                    step()
                }
            }
            check(row() == 17)
            check(rt.worldCraft(2, 1))
            place(39, 14, 4)
            inventory(1, 0, 0)
            check(stock[4] == 0 && page(Chandelier.PAGE).slice(3..6) == listOf(2, 2, 38, 15))
            walk(40)
            cut(38, 15)
            cut(38, 16)
            cut(37, 16)
            cut(39, 14)
            inventory(1, 3, 0)
            check(stock[4] == 1)
            walk(pit)
            place(45, 14, 4)
            check(page(Chandelier.PAGE)[3] == 1)
            check(rt.worldCraft(3, 1))
            inventory(2, 0, 0)
            check(stock[4] == 0)
            val stone = stock[3]
            val guide = page(Chandelier.PAGE)
            check(guide.slice(0..6) == listOf(0x43484e31, 43, 14, 2, 3, 46, 15))
            check(guide[8] in 0..2 && guide[9] == 0)
            val before = save()

            // Leave both mouths open. Only the back socket gets a living plug.
            // Keep this fork's cold loads separate from the paid Chime route.
            val moss = stock[1]
            check(moss > 0 && rt.worldTile(37, 16) == 0)
            fun mossBed() {
                check(rt.worldTile(37, 16) == 1 && rt.worldTile(38, 15) == 0 && rt.worldTile(38, 16) == 0)
                check(rt.worldTile(39, 14) == 0 && rt.worldTile(45, 14) == 4)
                check(stock[1] == moss - 1 && stock[4] == 0 && page(0)[22] and 1 == 0)
            }
            walk(40)
            place(37, 16, 1)
            step()
            walk(pit)
            inventory(2, 0, 0)
            mossBed()
            val green = page(Chandelier.PAGE)
            check(green.slice(0..6) == guide.slice(0..6) && green[8] == guide[8] && green[9] == -8) {
                "Verdigris missing on the unchimed iron face ${green.contentToString()}"
            }
            check(stock[3] == stone)
            reopen(save(), verdigris = true)
            mossBed()
            check(page(Chandelier.PAGE).contentEquals(green))
            cut(46, 15)
            inventory(2, 1, 1)
            mossBed()
            check(stock[3] == stone + 1 && page(Chandelier.PAGE)[9] == 0)
            place(46, 15, 3)
            reopen(save(), verdigris = true)
            mossBed()
            check(stock[3] == stone && page(Chandelier.PAGE)[9] == 0)
            cut(46, 15)
            reopen(save(), verdigris = true)
            inventory(2, 1, 1)
            mossBed()
            check(stock[3] == stone + 1 && page(Chandelier.PAGE)[9] == 0)
            reopen(before, verdigris = true)
            inventory(2, 0, 0)
            check(mossCold == 4 && stock[1] == moss && stock[3] == stone && rt.worldTile(37, 16) == 0)
            check(page(Chandelier.PAGE).contentEquals(guide) && page(0)[22] and 1 == 0)

            cut(46, 15)
            inventory(2, 0, 1)
            check(stock[3] == stone + 1)

            reopen(before)
            check(page(Chandelier.PAGE).contentEquals(guide))
            val wild = page(0)
            check(wild[9] == 99 && wild[22] and 1 == 0 && wild[24] == 1) { "Missing Chime ${wild.contentToString()}, ${stock.contentToString()}" }
            check(rt.waterRoad(sid, wild[10], 99, 4, reply) == 1)
            check(rt.waterRoad(sid, wild[10], 99, 4, reply) == 0)
            inventory(2, 0, 0)
            check(stock[3] == stone - 3 && page(0)[22] and 1 == 1)
            val tuned = page(Chandelier.PAGE)
            check(tuned.contentEquals(guide.copyOf().apply { this[9] = -8 }))
            reopen(save())
            check(page(Chandelier.PAGE).contentEquals(tuned))
            cut(tuned[5], tuned[6])
            inventory(2, 1, 1)
            check(stock[3] == stone - 2 && page(Chandelier.PAGE)[9] == 0)

            // A stone refill keeps the spent-ore journal across a cold load.
            place(46, 15, 3)
            reopen(save())
            check(stock[3] == stone - 3 && page(Chandelier.PAGE)[9] == 0)
            cut(46, 15)
            reopen(save())
            inventory(2, 1, 1)
            check(stock[3] == stone - 2 && stock[4] == 0 && page(0)[22] and 1 == 1)
            check(page(Chandelier.PAGE)[9] == 0 && cold == 4)
            sid = rt.worldDecode(sibling)
            check(sid > 0 && sibling.contentEquals(save()))
            inventory(0, 0, 0)
            check(meta[0] == 0L && stock.all { it == 0 } && page(0)[22] and 1 == 0)
            val overtones = "OVERTONES_JNI_PASS seed=142 lamp=45,14 iron=46,15 sockets=3 chime=3 " +
                "offset=${tuned[9]} ordinary=1,0 tuned=1,1 replay=0 cold=$cold fresh=1"
            val verdigris = "VERDIGRIS_JNI_PASS seed=142 moss=37,16 lamp=45,14 iron=46,15 chime=0 " +
                "offset=${green[9]} yield=1,1 replay=0 cold=$mossCold"
            return overtones + "\n" + verdigris
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
