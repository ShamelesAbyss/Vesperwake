// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Earn the flint knife and lamp on a fresh descent. Only in-memory saves are used. */
internal object WhalefallJourney {
    fun verify(runner: Instrumentation, checkpoint: ((ByteArray) -> Unit)? = null): String {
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
            fun step(axis: Double = 0.0, jump: Boolean = false) {
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            }
            fun row() = (pose[1] + .72).roundToInt()
            fun grounded() = meta[2] and 1L != 0L
            fun walk(column: Int) {
                repeat(1200) {
                    val dx = column + .5 - pose[0]
                    if (grounded() && abs(dx) < .02) return
                    step((dx / .11).coerceIn(-1.0, 1.0), grounded() && abs(dx) > 1.2)
                }
                error("Whalefall path blocked before column $column at ${pose.contentToString()}")
            }
            fun settle() {
                repeat(120) {
                    step()
                    if (grounded()) return
                }
                error("Whalefall found no footing at ${pose.contentToString()}")
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Whalefall cut $x,$y returned $result at ${meta[0]}")
                    }
                }
                error("Whalefall cut did not finish at $x,$y")
            }
            fun build(x: Int, y: Int, tile: Int) {
                step()
                check(rt.worldPlace(sid, meta[0], x, y, tile) == 0)
            }
            fun inventory(stone: Int, lumen: Int, copper: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                check(stock.contentEquals(intArrayOf(0, 1, 16, stone, lumen, 0))) { stock.contentToString() }
                check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(1, 0, copper, 0))) { ore.contentToString() }
                check(row() == 44 && abs(pose[0] + 8.5) < .02)
            }
            fun page() = IntArray(28).also {
                check(rt.waterRoad(sid, Chandelier.PAGE, 0, RootsPanel.QUERY, it) == 0)
            }
            fun skull(stage: Int) = page().also {
                check(it.slice(0..6) == listOf(0x57484c31, -10, 44, stage, 1, -8, 43) && it[8] == 2) {
                    it.contentToString()
                }
                val art = checkNotNull(Chandelier.read(it))
                check(art.fossil && art.stage == stage)
            }
            fun spent(tile: Int) {
                check(page()[0] != 0x57484c31)
                check(rt.worldTile(-10, 44) == tile && rt.worldTile(-8, 43) == 4)
                inventory(if (tile == 3) 8 else 9, 1, 1)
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
            step()
            walk(43)
            cut(42, 2)
            cut(41, 2)
            check(rt.worldCraft(2, 1))
            walk(-9)
            for (y in 0..24) {
                check(row() == y)
                cut(-9, y)
                settle()
            }
            inventory(8, 1, 0)
            skull(0)
            build(-8, 43, 4)
            inventory(8, 0, 0)
            skull(2)
            // The paid lamp stays lit in flight. Only the grounded seat offers the cut.
            step(jump = true)
            check(!grounded())
            skull(1)
            settle()
            val ready = skull(2)
            reopen()
            check(skull(2).contentEquals(ready))
            inventory(8, 0, 0)
            checkpoint?.invoke(checkNotNull(rt.worldEncode()))

            cut(-10, 44)
            spent(0)
            reopen()
            spent(0)
            // Replacing a spent tooth cannot restore the fossil or its two bonuses.
            build(-10, 44, 3)
            reopen()
            spent(3)
            cut(-10, 44)
            reopen()
            spent(0)
            return "WHALEFALL_JNI_PASS seed=142 skull=-10,44 lamp=-8,43 copper=${ore[2]} lumen=${stock[4]} refill=0 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
