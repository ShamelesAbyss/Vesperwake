// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Travel from an empty pack to the spill on Tiny 142. The only water
 * intervention is cutting the bank. Forks use paid native bytes in memory. */
internal object StormglassJourney {
    private const val UP = 65536 - 100

    private enum class Trial(val age: Int = 35) {
        WEST, EAST, UNOPENED, EARLY(11), LATE(47), VERTICAL, DIRECT, SKILL
    }

    fun verify(runner: Instrumentation): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x5757575757575757L
            val fresh = checkNotNull(rt.forgeBirth(142, UUID(id, id), 0, 1, null, IntArray(24), 1))
            var sid = rt.worldDecode(fresh)
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val words = IntArray(640)
            val reply = IntArray(28)
            fun page(n: Int) = IntArray(28).also {
                val code = if (n == 0) 0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid, n, 0, code, it) == 0)
                if (n == 0) check(it[0] == code && it[14] == 0)
            }
            fun use(n: Int, verb: Int) {
                val p = page(n)
                if (n != 7) check(verb in p.slice(3..6))
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun row() = (pose[1] + .72).roundToInt()
            fun grounded() = meta[2] and 1L != 0L
            fun walk(column: Int) {
                repeat(960) {
                    val dx = column + .5 - pose[0]
                    if (abs(dx) < .01 && grounded()) return
                    val before = pose[0]
                    val axis = (dx / .11).coerceIn(-1.0, 1.0)
                    step(axis)
                    if (abs(dx) >= .01 && grounded() && abs(before - pose[0]) < .001) step(axis, true)
                }
                error("Stormglass approach to $column blocked at ${pose.contentToString()}")
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Stormglass cut $x,$y returned $result")
                    }
                }
                error("Stormglass cut did not finish at $x,$y")
            }
            fun settle(y: Int) {
                repeat(120) {
                    step()
                    if (grounded() && row() == y) return
                }
                error("No landing at $y")
            }
            fun climb(y: Int) {
                step()
                step(jump = true)
                repeat(15) {
                    step()
                    if (pose[1] + .72 < y) {
                        check(rt.worldPlace(sid, meta[0], 42, y, 3) == 0)
                        return settle(y)
                    }
                }
                error("No room for step $y")
            }
            fun inventory() {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(ore))
            }
            fun save() = checkNotNull(rt.worldEncode())
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                inventory()
            }
            fun live() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), page(0)))
            fun shoot(aim: Int, verb: Int = 258) = rt.waterRoad(sid, page(0)[10], verb, aim, reply)

            repeat(30) { step() }
            inventory()
            check(stock.all { it == 0 } && page(4)[21] == 42)
            for (verb in 120..123) use(1, verb)
            walk(48)
            repeat(5) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            walk(52)
            check(page(1)[8] == 12)
            cut(53, 2)
            use(7, 231)
            use(5, 212)
            use(5, 213)
            walk(42)
            for (y in 2..13) {
                check(grounded() && row() == y)
                cut(42, y)
                settle(if (y == 13) 17 else y + 1)
            }
            check(rt.worldCraft(2, 1))
            walk(40)
            cut(38, 15)
            cut(38, 16)
            cut(37, 16)
            check(rt.worldCraft(3, 1))
            walk(45)
            cut(46, 15)
            cut(46, 16)
            cut(47, 16)
            inventory()
            check(ore.contentEquals(intArrayOf(2, 0, 0, 3)) && stock[3] == 15)
            check(page(5)[8] == 10 && page(5)[21] == 2 && page(5)[20] == 0)
            use(7, 234)
            use(5, 212)
            inventory()
            check(ore[3] == 2 && page(5)[8] == 9)
            check(page(5).slice(18..22) == listOf(0, 0, 6, 2, 5))
            walk(42)
            for (y in 15 downTo 3 step 2) climb(y)
            walk(52)
            walk(103)
            inventory()
            check(row() == 5 && stock[3] == 8)
            val dry = save()
            cut(104, 6)
            repeat(60) { step() }
            val spill = save()
            val batch = LumenQuadBatch(Stormglass.LIMIT + 2, 2)
            val small = LumenQuadBatch(14, 2)
            fun projection(arc: Stormglass, p: IntArray, animate: Boolean) {
                // Follow the waterline and the original warning while panning a pixel per tick.
                val cx = pose[0] + (12 - arc.rest) / 32.0
                val cy = pose[1] - .25
                batch.clear()
                arc.draw(batch, 320f, 180f, cx, cy, 32f, animate)
                check(batch.count == 14 && batch.dropped == 0)
                val f = batch.floats
                fun close(actual: Float, expected: Double) = check(abs(actual - expected) < .001)
                val hitX = 320 + (p[14] + .5 - cx) * 32
                val targetX = 320 + (p[18] / 64.0 - cx) * 32
                close(f[if (p[16] == 1) 0 else 2], hitX)
                close((f[9 * 16] + f[9 * 16 + 2]) * .5f, targetX)
                for (i in 0..1) {
                    val z = 180 + (p[15] + 1.0 - cy - p[21 + i] * .001) * 32
                    val rim = (2 + 5 * i) * 16
                    close((f[rim + 1] + f[rim + 3]) * .5f, z)
                }
                small.clear()
                arc.draw(small, 320f, 180f, cx, cy, 32f, animate)
                check(small.count == 0 && small.dropped == 0)
            }
            var cold = 0
            for (trial in Trial.entries) {
                open(if (trial == Trial.UNOPENED) dry else spill)
                val east = trial == Trial.EAST
                val interrupt = trial == Trial.WEST || east
                val side = if (east) -1 else 1
                val slot = if (east) 1 else 0
                if (east) walk(109)
                repeat(3) { step() }
                check(grounded() && row() == 5 && pose[0] == if (east) 109.5 else 103.5)
                check(page(5)[20] == 6 && shoot(UP) == 1)
                repeat(trial.age) { step() }
                check(page(5)[20] == 5 && live().recovery == 0)
                val aim = when (trial) {
                    Trial.VERTICAL -> 100
                    Trial.DIRECT -> (100 shl 16) or 30
                    else -> (side * 80 shl 16) or 60
                }
                val verb = if (trial == Trial.SKILL) 263 else 258
                check(shoot(aim, verb) == 1 && shoot(aim, verb) == 0)
                val cue = Stormglass.Cue()
                var impact: ByteArray? = null
                for (age in 0..21) {
                    if (age > 0) step()
                    val p = page(Fordlight.PAGE)
                    val arc = Stormglass.read(p)
                    val scene = live()
                    val hunter = checkNotNull(scene.patrol(slot))
                    val flank = checkNotNull(scene.patrol(1 - slot))
                    check(scene.recovery == maxOf(0, 11 - age) && page(5)[20] == 4)
                    if (age == 0) {
                        // The first arrow is still travelling skywards. Only the second
                        // leaves the player's hand on this tick.
                        check(words[1] == 2 && words[8] == 774 && words[12] < 0)
                        check(words[14] == 774 && words[15] == (pose[0] * 64).roundToInt())
                        check(words[16] == (pose[1] * 64).roundToInt() && words[18] > 0)
                        if (trial != Trial.VERTICAL) check(words[17] * side > 0)
                    }
                    if (age == 8 && interrupt) {
                        check(hunter.state == 7 && words[1] == 2)
                        check(words[15] / 64 == 106 - side && words[16] / 64 == 5)
                    }
                    if (age == 9) {
                        val state = when (trial) {
                            Trial.WEST, Trial.EAST -> 9
                            Trial.EARLY -> 6
                            Trial.LATE -> 8
                            else -> 7
                        }
                        check(hunter.state == state && flank.hp == 40)
                        check(hunter.hp == if (trial == Trial.DIRECT) 14 else 40)
                        check(scene.contacts == if (trial == Trial.DIRECT) 1 else 0)
                        if (interrupt) {
                            check(flank.state == if (east) 6 else 7)
                            impact = save()
                        }
                    }
                    if (age == 20 && (trial == Trial.UNOPENED || trial == Trial.SKILL)) {
                        // Same paid arrow without a valid discharge. The warning fires.
                        check(hunter.state == 8 && words[1] == 2 && words[14] ushr 16 == 1)
                    }
                    if (interrupt) {
                        check(hunter.hp == 40 && flank.hp == 40 && scene.contacts == 0 && scene.riposte == 0)
                        if (age >= 9) check(words[1] == 1 && words[8] == 774 && words[12] < 0)
                    }
                    if (!interrupt || age !in 9..20) {
                        check(arc == null && (13..27).all { p[it] == 0 }) { "Unexpected Stormglass $trial +$age" }
                        continue
                    }
                    checkNotNull(arc) { "Missing Stormglass $trial +$age: ${p.contentToString()}" }
                    check(hunter.state == 9 && p.slice(13..20) == listOf(
                        0x53544731, 106 - side, 5, side, 106, if (east) 6789 else 6843, 346, 21 - age
                    ))
                    check(p[21] in 250..1000 && p[22] in 250..1000 && (23..27).all { p[it] == 0 })
                    check(arc.span == 2 && arc.side == side && arc.rest == 21 - age)
                    check(arc.targetX64 == (hunter.x * 64).roundToInt() && arc.targetY64 == (hunter.y * 64).roundToInt())
                    check(cue.hear(sid, meta[0], arc, true) == (age == 9))
                    check(!cue.hear(sid, meta[0], arc, true))
                    projection(arc, p, true)
                    projection(arc, p, false)
                }
                if (interrupt) {
                    runner.runOnMainSync { rt.close() }
                    rt = EidolithNativeRuntime()
                    check(rt.start())
                    open(checkNotNull(impact))
                    check(ore[3] == 2 && page(5).slice(18..22) == listOf(0, 0, 4, 2, 5))
                    check(rt.readLeviathanFrame(words) == 8 && words[1] == 0 && words[3] == 0)
                    repeat(13) {
                        check(Stormglass.read(page(Fordlight.PAGE)) == null)
                        step()
                    }
                    cold++
                }
            }
            check(cold == 2)
            return "STORMGLASS_JNI_PASS seed=142 iron=3,2 arrows=6,4 bank=104,6 impact=105,107 " +
                "hunter=106,5 age=9 flash=12 hp=40 contacts=0 sides=2 quads=14 cue=1 negatives=6 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
