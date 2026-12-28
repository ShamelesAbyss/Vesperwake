// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.SurveyorFlight
import com.shamelessabyss.vesperwake.core.SurveyorStride
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Earn the Marsh Seal on foot in a Tiny world. No player slot or
 * injected victory flags. The saddle is temporary, its unlock permanent. */
internal object BridleJourney {
    fun verify(runner: Instrumentation): String {
        var rt = EidolithNativeRuntime()
        val mounted: ByteArray
        val receipt = try {
            check(rt.start())
            val id = 0x4242424242424242L
            val fresh = checkNotNull(rt.forgeBirth(142, UUID(id, id), 0, 1, null, IntArray(24), 1))
            var sid = rt.worldDecode(fresh)
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val reply = IntArray(28)
            fun page(n: Int) = IntArray(28).also {
                val code = if (n == 0) 0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid, n, 0, code, it) == 0)
            }
            fun act(verb: Int) {
                val p = page(0)
                val slot = when (verb) {
                    p[8] -> 3
                    p[9] -> 4
                    p[26] -> 5
                    else -> error("Missing $verb in ${p.contentToString()}")
                }
                check(rt.waterRoad(sid, p[10], verb, slot, reply) == 1)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun row() = (pose[1] + .72).roundToInt()
            fun grounded() = meta[2] and 1L != 0L
            fun walk(column: Int) {
                repeat(700) {
                    val dx = column + .5 - pose[0]
                    if (abs(dx) < .01 && grounded()) return
                    val before = pose[0]
                    val axis = (dx / .11).coerceIn(-1.0, 1.0)
                    step(axis)
                    if (abs(dx) >= .01 && grounded() && abs(before - pose[0]) < .001) step(axis, true)
                }
                error("Regent approach to $column blocked at ${pose.contentToString()}")
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Bridle cut $x,$y returned $result")
                    }
                }
                error("Incomplete cut at $x,$y")
            }
            fun inventory() = check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            fun save() = checkNotNull(rt.worldEncode())
            fun saddle() = rt.waterRoad(sid, page(0)[10], 260, 0, reply)
            fun locked() {
                val p = page(96)
                check(p[23] == 0 && p[16] == 0 && saddle() == 0)
                check(page(96).contentEquals(p))
            }
            fun claimed(riding: Boolean) {
                val wild = page(0)
                val p = page(96)
                check(wild[12] == 1 && wild[23] == 1 && p[23] == 1)
                check(p[16] == (if (riding) 1 else 0) && p[20] == 0)
            }

            repeat(20) { step() }
            inventory()
            check(stock.all { it == 0 })
            locked()
            walk(47)
            for (y in 2..3) for (x in 46 downTo 45) cut(x, y)
            inventory()
            check(stock[3] == 4)
            act(99)
            walk(98)
            repeat(6) { step() }
            check(grounded() && row() == 7 && page(0)[11] == 1)
            inventory()
            check(stock[3] == 1)
            locked()
            act(85)
            var warnings = 0
            var counters = 0
            for (tick in 1..2300) {
                step()
                val p = page(0)
                when (p[14]) {
                    1 -> {
                        warnings++
                        repeat(16) { step() }
                        act(if (p[19] % 2 == 1) 86 else 87)
                    }
                    3 -> if (p[8] == 88) {
                        repeat(12) { step() }
                        act(88)
                        counters++
                    }
                    4 -> break
                    5 -> error("Lost to the Regent")
                }
            }
            check(page(0)[14] == 4 && warnings == 3 && counters == 3)
            // Winning alone leaves the saddle locked until the seal is claimed.
            locked()
            act(89)
            inventory()
            check(stock.contentEquals(intArrayOf(0, 3, 0, 0, 0, 0)))
            val earned = stock.copyOf()
            claimed(false)
            val onFoot = save()
            check(saddle() == 1)
            claimed(true)
            check(onFoot.contentEquals(save()))
            check(rt.waterRoad(sid, meta[0].toInt(), 264, 1, reply) == 0)

            val hero = Sandbox(142)
            val flight = SurveyorFlight()
            val stride = SurveyorStride()
            val poses = mutableSetOf<Int>()
            val batch = LumenQuadBatch(3, 1)
            fun ride(axis: Double = 0.0, jump: Boolean = false): Int {
                val beforeX = pose[0]
                val beforeY = pose[1]
                step(axis, jump)
                val tick = meta[0]
                val ground = grounded()
                val dx = pose[0] - beforeX
                val dy = pose[1] - beforeY
                check(abs(dx - axis * .155) < 1e-8)
                val p = page(96)
                val kit = RootsPanel(0, page(1), IntArray(0), IntArray(0), riding = p[16] == 1,
                    guarding = p[17], hooked = p[20] == 1, hasStag = p[23] == 1)
                check(kit.hasStag && kit.riding && !kit.dead && !kit.hooked && kit.guarding == 0)
                check(TrailPose.choose(kit, ground, false, dx != 0.0, tick, true) == TrailPose.NORMAL)
                hero.applyAuthoritativeMotion(pose[0], pose[1], pose[2], jump, ground, tick)
                stride.observe(hero, false)
                val air = flight.observe(hero)
                val frame = Bridle.frame(ground, dx, dy, stride.phase, .5, tick, air, flight.landingAge, true)
                val rider = Bridle.pose(frame)
                check(rider.bridle && rider.rideStep == frame && rider.slot == 278 + frame)
                val hoof = Bridle.hoof(180f, 180f - pose[1].toFloat() * 32f, 32f, pose[1], ground)
                val seat = Bridle.riderY(hoof, 32f, frame)
                batch.clear()
                check(BridleArt.draw(batch, 320f, hoof, 32f, dx < 0, frame))
                batch.surveyor(0, 320f, seat, 32f, dx < 0, rider)
                check(batch.count == 3 && batch.dropped == 0 && batch.criticalDrops == 0)
                poses.add(frame)
                return frame
            }
            repeat(144) { check(ride() in 0..3) }
            for (direction in listOf(-1.0, 1.0)) {
                repeat(9) { check(ride(direction) in 4..11 && grounded()) }
            }
            repeat(6) { ride(-1.0) }

            // Take the two-tile eastern shelf, descend one step to face the
            // cliff, then clear the three-tile western lip on the return.
            fun leap(axis: Double, duration: Int, floor: Int) {
                val y = pose[1]
                val frames = mutableListOf<Int>()
                for (age in 1..duration) {
                    val frame = ride(axis, jump = age == 1)
                    if (age == 1) check(abs(pose[1] - y + .352) < 1e-8)
                    if (age == 20) check(abs(pose[1] - y + 3.62) < 1e-8)
                    check(grounded() == (age == duration))
                    if (frames.lastOrNull() != frame) frames.add(frame)
                }
                check(frames == listOf(12, 13, 14, 15) && row() == floor)
            }
            leap(1.0, 35, 5)
            repeat(40) {
                if (pose[0] > 99.55 || !grounded()) ride(((99.5 - pose[0]) / .155).coerceIn(-1.0, 1.0))
            }
            check(grounded() && row() == 6 && pose[0] == 99.5)
            leap(-1.0, 29, 3)
            check(poses == (0..15).toSet())
            val ledge = pose.copyOf()
            mounted = save()
            check(saddle() == 1)
            claimed(false)
            val x = pose[0]
            repeat(5) { step(-1.0) }
            check(abs(pose[0] - x + 5 * .11) < 1e-8 && grounded())
            val y = pose[1]
            step(jump = true)
            check(!grounded() && abs(pose[1] - y + .282) < 1e-8)

            runner.runOnMainSync { rt.close() }
            rt = EidolithNativeRuntime()
            check(rt.start())
            sid = rt.worldDecode(mounted)
            check(sid > 0 && mounted.contentEquals(save()))
            inventory()
            check(earned.contentEquals(stock) && ledge.contentEquals(pose))
            claimed(false)
            check(saddle() == 1)
            step(-1.0)
            check(abs(pose[0] - ledge[0] + .155) < 1e-8)
            claimed(true)
            check(saddle() == 1)
            claimed(false)
            "BRIDLE_JNI_PASS seed=142 arena=98,7 stone=4,1,0 moss=3 warnings=3 counters=3 " +
                "gate=3 poses=16 speed=155,110 jumps=35,29 dismount=1 cold=1"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
        return receipt + "\n" + CourserJourney.verify(runner, mounted)
    }
}
