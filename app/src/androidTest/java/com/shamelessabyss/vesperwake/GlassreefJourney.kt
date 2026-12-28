// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Cultivate a shelf in a fresh Tiny 142 pit. All four saves stay in memory. */
internal object GlassreefJourney {
    fun verify(runner: Instrumentation): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x2323232323232323L
            var sid = rt.worldDecode(checkNotNull(rt.forgeCreate(142, UUID(id, id), 0, 1, null, IntArray(24))))
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)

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
                error("Glassreef path blocked before column $column")
            }
            fun read(n: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun use(n: Int, verb: Int) {
                val page = read(n)
                check((3..6).any { page[it] == verb })
                check(rt.waterRoad(sid, page[1], verb, 0, IntArray(28)) == 1)
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Glassreef cut $x,$y returned $result at ${meta[0]}")
                    }
                }
                error("Glassreef cut did not finish at $x,$y")
            }
            fun build(x: Int, y: Int, tile: Int) {
                step()
                check(rt.worldPlace(sid, meta[0], x, y, tile) == 0)
            }
            fun inventory(moss: Int, copper: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock[1] == moss && stock[4] == 0)
                check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(1, 0, copper, 0)))
            }
            var cold = 0
            fun reopen() {
                val bytes = checkNotNull(rt.worldEncode())
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
                cold++
            }

            repeat(30) { step() }
            check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock.all { it == 0 })
            val spawn = floor(pose[0]).toInt()
            val pit = read(4)[21]
            check(pit == 42)
            val side = pit.compareTo(spawn)
            for (verb in 120..123) use(1, verb)
            walk(spawn + 4 * side)
            repeat(read(1)[19]) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            walk(spawn)
            use(3, 163)
            use(3, 164)
            cut(spawn - side, row())
            check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock[1] == 1 && stock[4] == 1)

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
            build(39, 14, 4)
            check(rt.worldCraft(2, 1))
            inventory(1, 0)
            val stones = stock[3]
            build(43, 16, 3)
            val before = read(Chandelier.PAGE)
            check(before.slice(1..6) == listOf(41, 14, 2, 2, 38, 15) && before[8] != 3)
            build(43, 15, 1)
            inventory(0, 0)
            check(stock[3] == stones - 1)
            val guide = read(Chandelier.PAGE)
            check(Chandelier.read(guide) != null && guide[8] == 3 && guide.slice(1..6) == before.slice(1..6))
            reopen()
            check(read(Chandelier.PAGE).contentEquals(guide))
            inventory(0, 0)

            cut(guide[5], guide[6])
            reopen()
            inventory(1, 1)
            check(stock[3] == stones)
            // Filling a spent vein must not make either paid drop repeatable.
            build(38, 15, 3)
            reopen()
            inventory(1, 1)
            check(stock[3] == stones - 1)
            cut(38, 15)
            inventory(1, 1)
            check(stock[3] == stones)
            cut(43, 15)
            reopen()
            inventory(2, 1)
            return "GLASSREEF_JNI_PASS seed=142 lamp=39,14 shelf=43,15 copper=${ore[2]} moss=${stock[1]} refill=0 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
