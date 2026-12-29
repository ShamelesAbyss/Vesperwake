// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import kotlin.math.abs
import kotlin.math.roundToInt

/** Carry the one market Lumen from Echohover down to the quarry.
 * Compare the same two faces with and without their own light. */
internal object UnderstoryJourney {
    fun verify(runner: Instrumentation, shaft: ByteArray): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val batch = LumenQuadBatch(Understory.LIMIT)
            var sid = 0L
            var cold = 0
            fun save() = checkNotNull(rt.worldEncode())
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            }
            fun reopen() {
                val bytes = save()
                val here = pose.copyOf()
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                open(bytes)
                check(pose.contentEquals(here))
                cold++
            }
            fun inventory(stone: Int, lumen: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                check(stock.contentEquals(intArrayOf(0, 0, 0, stone, lumen, 0)))
                check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(0, 2, 0, 0)))
            }
            fun page(id: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, id, 0, RootsPanel.QUERY, it) == 0)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun tile(x: Int, y: Int) = rt.worldTile(x, y)
            fun cut(x: Int, y: Int, material: Int, ticks: Int, assisted: Boolean = false) {
                check(tile(x, y) == material)
                for (n in 1..ticks) {
                    step()
                    check(abs(pose[0] - 42.5) < .01 && meta[2] and 1L != 0L)
                    val result = rt.worldWorkMine(sid, meta[0], x, y)
                    val receipt = page(121)
                    check(result == if (n == ticks) 3 else 2) {
                        "Understory cut $x,$y stroke $n/$ticks returned $result"
                    }
                    if (result == 2) {
                        val progress = if (assisted) n * 2 else n
                        check(receipt.slice(0..5) == listOf(0x4d494e31, x, y, material,
                            progress, if (assisted) 1 else 0)) { receipt.contentToString() }
                        check(tile(x, y) == material)
                    } else check(receipt.all { it == 0 } && tile(x, y) == 0)
                }
            }
            fun canopy(lampSide: Int = 0, spent: Int = 0, moving: Boolean = false, single: Boolean = false): List<Int> {
                val before = if (moving) null else save()
                val p = page(126)
                val phase = (meta[0] % 240).toInt()
                // The original chandelier remains independently readable at the landing.
                if (!moving) check(p.slice(0..9) == listOf(0x43484e31, 41, 14, abs(lampSide),
                    0, 0, 0, phase, 1, 0))
                val grove = checkNotNull(Understory.read(p)) { p.contentToString() }
                check(grove.x == 42 && grove.floor == 17 && grove.depth == 3 && grove.phase == phase)
                check(grove.variant == if (grove.dir == 1) 3 else 1)
                if (spent != 0 || single) check(grove.sibling == null && p.slice(23..27).all { it == 0 })
                else {
                    val mate = checkNotNull(grove.sibling)
                    check(mate.dir == -grove.dir && mate.variant == (grove.variant xor 2) &&
                        mate.stage == 0 && mate.phase == phase && mate.x == 42 && mate.floor == 17)
                }
                if (spent != 0) check(grove.dir == -spent && !grove.lit)
                else if (lampSide == 0) check(!grove.lit)
                else check(grove.dir == lampSide && grove.lit)
                batch.clear()
                check(grove.draw(batch, 256f, 192f, pose[0], pose[1], 32f, true))
                check(batch.count in 1..Understory.LIMIT && batch.dropped == 0)
                // The actual stream must fit between the landing and the wall.
                // The lamp occupies the lower outer cell, including after a cut.
                val origin = 256f + (42.5 - pose[0]).toFloat() * 32f
                val bottom = 192f + (17 - pose[1]).toFloat() * 32f
                val f = batch.floats
                for (i in 0 until batch.count * 16 step 16) {
                    val a = grove.dir * (f[i] - origin)
                    val b = grove.dir * (f[i + 2] - origin)
                    check(minOf(a, b) >= 15.999f && maxOf(a, b) <= 80.001f)
                    check(f[i + 1] >= bottom - 96f && f[i + 3] <= bottom)
                    if (grove.lit) check(maxOf(a, b) <= 48.001f || f[i + 3] <= bottom - 32f)
                }
                if (before != null) check(before.contentEquals(save()))
                return p.slice(15..27)
            }

            open(shaft)
            inventory(11, 1)
            cut(42, 13, 3, 15)
            for (n in 1..60) {
                step()
                if (meta[2] and 1L != 0L && (pose[1] + .72).roundToInt() == 17) break
            }
            check(meta[2] and 1L != 0L && (pose[1] + .72).roundToInt() == 17)
            inventory(12, 1)
            val floor = save()
            val dim = canopy()
            for (side in listOf(-1, 1)) {
                open(floor)
                val lamp = 42 + 2 * side
                val face = 42 + side
                check(tile(lamp, 16) == 0 && tile(lamp, 17) == 3 && tile(face, 13) == 3)
                step()
                check(rt.worldPlace(sid, meta[0], lamp, 16, 4) == 0)
                inventory(12, 0)
                val lit = save()
                val light = canopy(side)
                reopen()
                inventory(12, 0)
                check(tile(lamp, 16) == 4 && canopy(side) == light)

                // Follow the real camera right through the jump and across
                // to the opposite shelf. Every frame must keep its world anchor.
                for (n in 1..64) {
                    step(jump = n == 1)
                    if (n == 1) check(pose[2] < 0 && meta[2] and 1L == 0L)
                    check(canopy(side, moving = true)[7] == light[7])
                    if (meta[2] and 1L != 0L) break
                }
                check(meta[2] and 1L != 0L && (pose[1] + .72).roundToInt() == 17)
                val opposite = 42.5 - 2 * side
                for (n in 1..32) {
                    step(((opposite - pose[0]) / .11).coerceIn(-1.0, 1.0))
                    check(canopy(side, moving = true)[7] == light[7])
                    if (abs(pose[0] - opposite) < .01) break
                }
                check(abs(pose[0] - opposite) < .01 && meta[2] and 1L != 0L)

                // Removal must revoke the bonus before the very next cut.
                open(lit)
                cut(lamp, 16, 4, 22)
                inventory(12, 1)
                check(canopy()[3] == dim[3])
                cut(face, 17, 3, 15)
                inventory(13, 1)
                open(lit)
                cut(42 - side, 17, 3, 15)
                inventory(13, 0)
                canopy(side, single = true)

                open(lit)
                cut(face, 17, 3, 8, assisted = true)
                inventory(13, 0)
                val after = canopy(side, spent = side)
                reopen()
                inventory(13, 0)
                check(tile(face, 17) == 0 && tile(lamp, 16) == 4)
                check(canopy(side, spent = side) == after)
                cut(lamp, 16, 4, 22)
                inventory(13, 1)
                reopen()
                inventory(13, 1)
                check(tile(lamp, 16) == 0 && tile(face, 17) == 0 && tile(42 - side, 17) == 3)
                canopy(spent = side)
            }
            check(cold == 6)
            return "UNDERSTORY_JNI_PASS seed=142 floor=42,17 lamps=40,44 cuts=41,43 " +
                "lit=8 dark=15 opposite=15 reclaim=22 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
