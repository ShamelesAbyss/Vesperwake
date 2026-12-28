// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import kotlin.math.abs
import kotlin.math.roundToInt

/** The hook comes from the two-lamp iron seam; the replanted fir
 * and the flight home are paid for in that same expedition. */
internal object WingoverJourney {
    fun verify(runner: Instrumentation): String {
        lateinit var exit: ByteArray
        val chamber = ChorusglassJourney.verify(runner) { exit = it }
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val reply = IntArray(28)
            var sid = 0L
            fun page(n: Int) = IntArray(28).also {
                val query = if (n == 0) 0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid, n, 0, query, it) == 0)
                if (n == 0) check(it[0] == query && it[14] == 0)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun save() = checkNotNull(rt.worldEncode())
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            }
            fun use(n: Int, verb: Int) {
                val p = page(n)
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
            }
            fun row() = (pose[1] + .72).roundToInt()
            fun grounded() = meta[2] and 1L != 0L
            fun walk(column: Int) {
                repeat(if (column == 96 || column == 52) 1650 else 150) {
                    val dx = column + .5 - pose[0]
                    if (abs(dx) < .01 && grounded()) return
                    val axis = (dx / .11).coerceIn(-1.0, 1.0)
                    val x = pose[0]
                    step(axis)
                    if (abs(dx) >= .01 && abs(x - pose[0]) < .001 && grounded()) step(axis, true)
                }
                error("Wingover approach to $column blocked at ${pose.contentToString()}")
            }
            fun land(y: Int) {
                repeat(120) {
                    step()
                    if (grounded() && row() == y) return
                }
                error("Wingover landing on $y blocked at ${pose.contentToString()}")
            }
            var cold = 0
            fun reopen(bytes: ByteArray) {
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                open(bytes)
                cold++
            }
            fun climb(x: Int, y: Int) {
                step()
                step(jump = true)
                repeat(15) {
                    step()
                    if (pose[1] + .72 < y) {
                        check(rt.worldPlace(sid, meta[0], x, y, 3) == 0)
                        land(y)
                        return
                    }
                }
                error("Wingover missing shaft step at $y")
            }
            fun supplies(stone: Int, lamps: Int, timber: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                check(stock.contentEquals(intArrayOf(0, 1, 11, stone, lamps, 0)))
                check(page(1)[8] == timber && page(5)[21] == 15 && page(5)[17].hasKit(15))
            }

            // The shaft passes directly under the Moonfir lamp post.
            open(exit)
            supplies(27, 5, 8)
            walk(213)
            for (y in 49 downTo 7 step 2) climb(213, y)
            climb(213, 6)
            walk(211)
            val grove = page(HorizonWindow.PAGE)
            check(grove[4] == 211 && grove[5] == 6 && grove[2] and 1 == 0)
            supplies(4, 5, 8)
            step()
            check(rt.worldPlace(sid, meta[0], 213, 2, 4) == 0)
            walk(213)
            check(page(HorizonWindow.PAGE)[2] and 1 == 1 && page(1)[15] == 214)
            repeat(page(1)[19]) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            check(Nightjar.read(page(Nightjar.PAGE)) == null)
            use(1, 126)
            reopen(save())
            supplies(4, 4, 19)
            check(Nightjar.read(page(Nightjar.PAGE))?.action == 0)
            walk(96)
            climb(96, 5)
            walk(52)
            supplies(3, 4, 19)
            check(row() == 2 && abs(pose[0] - 52.5) < .01)
            val home = save()
            val words = IntArray(640)
            val batch = LumenQuadBatch(WingoverLine.LIMIT).apply { artReady = true }
            fun live() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), page(0)))
            fun strike(aim: Int) = rt.waterRoad(sid, page(0)[10], 258, aim, reply)
            fun glide() = checkNotNull(Nightjar.read(page(Nightjar.PAGE))).also {
                check(it.action == 2 && !it.diving && !grounded())
            }
            fun tether(slot: Int, left: Int) {
                val field = live()
                val action = page(96)
                val gear = page(5)
                val bird = glide()
                val kit = RootsPanel(0, gear, IntArray(0), IntArray(0), worn = gear[17],
                    riding = action[16] == 1, crouched = action[16] == 2, guarding = action[17],
                    hooked = action[20] == 1, castX = action[25], castY = action[26], castWord = action[27])
                val caught = Wingover.caught(kit, field, bird, true)
                check(Wingover.caught(kit, field, bird, false) == null)
                if (left == 0) {
                    check(kit.castX == 0 && caught == null)
                    return
                }
                val sign = if (slot == 0) 1 else -1
                check(field.recovery == left && kit.castX == sign * (1200 + slot * 32 + left))
                checkNotNull(caught)
                check(caught.slot == slot && caught.hp == 22 && caught.state == 9)
                val body = Wingover.pose(left)
                check(body == when (left) {
                    in 13..15 -> TrailPose.PLUNGE
                    in 10..12 -> TrailPose.STOOP
                    in 7..9 -> TrailPose.SAIL_2
                    in 4..6 -> TrailPose.SAIL_1
                    else -> TrailPose.SAIL_0
                })
                // The far end stays on the same hunter even after crossing over it.
                batch.clear()
                WingoverLine.draw(batch, body, caught, left, sign < 0, 320f, 180f,
                    320f, 180f, pose[0], pose[1], 32f)
                check(batch.count == WingoverLine.LIMIT && batch.dropped == 0)
                fun center(offset: Int) = (batch.floats[offset] + batch.floats[offset + 2]) * .5
                check(abs(center(18 * 16) - (320 + (caught.x - pose[0]) * 32)) < .001)
                check(abs(center(18 * 16 + 1) - (180 + (caught.y - pose[1]) * 32)) < .001)
            }
            fun engage(side: Int, level: Boolean = false) {
                open(home)
                check(strike(65436) == 1)
                repeat(19) { step(if (it < 12) side.toDouble() else 0.0, it == 0 || it == 17) }
                val slot = if (side > 0) 0 else 1
                val threat = checkNotNull(live().patrol(slot))
                check(threat.state == 7 && threat.hp == 40 && pose[2] > 0 && live().contacts == 0)
                tether(slot, 0)
                val aim = (70 * side shl 16) or (if (level) 0 else 70)
                check(strike(aim) == 1 && strike(aim) == 0)
                val hit = live()
                check(hit.contacts == 1 && hit.blocks == 0 && hit.recovery == 15)
                check(hit.patrol(slot)?.hp == 22 && hit.patrol(slot)?.state == 9)
                check(hit.patrol(1 - slot)?.hp == 40)
                tether(slot, if (level) 0 else 15)
            }
            for (side in intArrayOf(1, -1)) {
                engage(side)
                val slot = if (side > 0) 0 else 1
                val x = pose[0]
                val y = pose[1]
                for (age in 1..15) {
                    step(side.toDouble())
                    check(abs(pose[0] - x - age * side * .23) < 1e-7)
                    check(abs(pose[1] - y - age * .043) < 1e-7)
                    tether(slot, 15 - age)
                }
                val field = live()
                check(field.contacts == 1 && field.recovery == 0)
                check((pose[0] - checkNotNull(field.patrol(slot)).x) * side > 1)
                step(side.toDouble())
                check(abs(pose[0] - x - side * (15 * .23 + .11)) < 1e-7)
                tether(slot, 0)
            }

            // Release steering and then resume. The old hook cannot restart.
            engage(1)
            val flying = save()
            val start = pose[0]
            step()
            check(pose[0] == start)
            tether(0, 0)
            step(1.0)
            check(abs(pose[0] - start - .11) < 1e-7)
            tether(0, 0)

            // Matched warning breaks. Only the flat first stroke leaves a
            // turn available for the opposite hunter in this same glide.
            for (level in listOf(true, false)) {
                engage(1, level)
                repeat(15) { step(-1.0) }
                repeat(2) { step() }
                tether(0, 0)
                check(abs(pose[0] - 52.17) < 1e-7 && live().patrol(1)?.state == 7)
                check(strike((-85 shl 16) or 50) == 1)
                val flank = live()
                check(flank.contacts == 2 && flank.patrol(1)?.state == 9)
                check(flank.patrol(0)?.hp == 22 && flank.patrol(1)?.hp == 22)
                tether(1, if (level) 15 else 0)
                step(-1.0)
                check(abs(pose[0] - 52.17 + (if (level) .23 else .11)) < 1e-7)
            }

            // A new air session loses the temporary line and cannot mint
            // another carry before landing, even on a clean warning break.
            reopen(flying)
            supplies(3, 4, 19)
            check(cold == 2 && abs(pose[0] - start) < 1e-7 && page(96)[25] == 0)
            check(Nightjar.read(page(Nightjar.PAGE))?.action == 1)
            check(strike(65436) == 1)
            repeat(19) { step(if (it < 5) 1.0 else 0.0, it == 0) }
            check(live().patrol(0)?.state == 7 && strike((86 shl 16) or 48) == 1)
            check(live().patrol(0)?.state == 9 && live().patrol(0)?.hp == 22)
            tether(0, 0)
            return chamber + "\nWINGOVER_JNI_PASS seed=142 moonfir=211,6 hook=15 east=1215 west=-1247 " +
                "hp=22 ticks=15 neutral=1 spent=1 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
