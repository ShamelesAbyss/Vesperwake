// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.SurveyorFlight
import com.shamelessabyss.vesperwake.core.SurveyorStride
import kotlin.math.abs
import kotlin.math.roundToInt

/** The same water fills two different excavations. A narrow shaft covers
 * the Hero through the apex. The wider pool exposes the head mid-stroke. */
internal object UndertowJourney {
    fun verify(runner: Instrumentation, full: ByteArray, checkpoint: ((ByteArray) -> Unit)? = null): String {
        val rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val original = full.copyOf()
            val pos = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val field = IntArray(640)
            val wake = LumenQuadBatch(14, 2)
            var sid = 0L
            fun page(n: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun inventory() {
                check(rt.worldReadSnapshot(pos, stock, meta) == 0 && rt.worldMineralState(ore))
                check(ore[1] == 2)
            }
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
                inventory()
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pos, meta) >= 0)
            fun grounded() = meta[2] and 1L != 0L
            fun row() = (pos[1] + .72).roundToInt()
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Undertow cut $x,$y returned $result at ${meta[0]}")
                    }
                }
                error("Unfinished Undertow cut at $x,$y")
            }
            fun excavate(width: Int): ByteArray {
                open(full)
                check(page(Chandelier.PAGE).take(4) == listOf(0x53494c31, -131, 1, 5))
                val stone = stock[3]
                val earth = stock[2]
                repeat(55) { step(((-130.5 - pos[0]) / .068).coerceIn(-1.0, 1.0)) }
                for (y in 2..4) {
                    check(grounded() && row() == y)
                    // Cut the neighbouring column first, then our footing.
                    if (width == 2) cut(-132, y)
                    cut(-131, y)
                    repeat(90) { step() }
                }
                check(grounded() && row() == 5 && pos[0] == -130.5)
                inventory()
                check(stock[2] == earth + width * 2 + 1 && stock[3] == stone + width - 1)
                return checkNotNull(rt.worldEncode())
            }
            fun cross(pool: ByteArray, direction: Int) {
                open(pool)
                val items = stock.copyOf()
                val minerals = ore.copyOf()
                val target = if (direction > 0) -131.5 else -130.5
                repeat(36) { step(((target - pos[0]) / .068).coerceIn(-1.0, 1.0)) }
                val start = meta[0]
                check(pos[0] == target && grounded() && row() == 5)
                val hero = Sandbox(38)
                val flight = SurveyorFlight()
                val stride = SurveyorStride()
                val strokes = mutableListOf<Int>()
                for (age in 0..33) {
                    val jump = age == 1
                    // Reverse the stick as ascent ends. Both the outward
                    // and returning leg must obey the native water drag.
                    val axis = if (age <= 16) direction else -direction
                    if (age > 0) step(axis.toDouble(), jump)
                    val tick = meta[0]
                    val ground = grounded()
                    val dx = if (age == 0) 0.0 else pos[0] - hero.x
                    val dy = if (age == 0) 0.0 else pos[1] - hero.y
                    check(tick == start + age && ground == (age == 0 || age == 33))
                    if (age in 1..32) check(abs(dx - axis * .068) < 1e-8)
                    hero.applyAuthoritativeMotion(pos[0], pos[1], pos[2], jump, ground, tick)
                    stride.observe(hero, false)
                    val air = flight.observe(hero)
                    val water = page(Fordlight.PAGE)
                    val ford = checkNotNull(Fordlight.read(water))
                    val kit = RootsPanel(0, page(1), IntArray(0), IntArray(0), ford = ford)
                    val action = page(96)
                    check(!kit.dead && action[16] == 0 && action[17] == 0 && action[20] == 0 && action[27] == 0)
                    check(rt.readLeviathanFrame(field) == 8 && field[5] ushr 8 == 0)
                    check(water[6] == 1 && water[12] == if (ground) 1 else 0)
                    val settling = air == SurveyorFlight.Pose.LAND && (dx == 0.0 || flight.landingAge <= 1)
                    val walk = HeroStride.layer(TrailPose.NORMAL, kit, ground, false, dx, stride.phase,
                        .5, tick, true, settling, null)
                    val base = Arcfall.layer(walk, kit, air, flight.landingAge, dy, true)
                    val body = ford.layer(base, hero.x, hero.y, ground, dx, dy, stride.phase, .5, tick)
                    val deep = direction == 0 || age !in 8..25
                    check((water[4] >= 750 && water[5] >= 750) == deep) {
                        "Undertow direction=$direction age=$age ${water.take(13)}"
                    }
                    when {
                        age == 0 -> check(body.wadeStep in 8..9)
                        age == 33 -> check(body == TrailPose.LAND_TOUCH && body == base)
                        !deep -> check(body == if (dy < 0) TrailPose.WATER_RISE else TrailPose.WATER_FALL)
                        else -> {
                            check(base.arcfall && base.airborne && body.swimming && body.airborne && !body.combat)
                            check(body.swimStep in (if (dy < 0) 0..5 else 6..11))
                            strokes.add(body.swimStep)
                            check(ford.layer(TrailPose.LUNGE, hero.x, hero.y, false, dx, dy, stride.phase, .5, tick)
                                == TrailPose.LUNGE)
                            check(ford.layer(base, hero.x + 1, hero.y, false, dx, dy, stride.phase, .5, tick) == base)
                            // Half-tick follow camera, no look or recoil.
                            wake.clear()
                            ford.wake(wake, body, 320f, 180f, 320f, 180f, hero.x - dx * .5,
                                hero.y - dy * .5, 32f, dx < 0, tick)
                            check(wake.count == 4 && wake.dropped == 0)
                            for (i in 0 until wake.count) {
                                val j = i * 16
                                check(wake.floats[j + 3] < 180f)
                                check(if (dx < 0) wake.floats[j + 2] < 320f else wake.floats[j] > 320f)
                            }
                        }
                    }
                    check(body.swimming == (!ground && deep))
                }
                check(strokes.size == if (direction == 0) 32 else 14)
                check(strokes == strokes.sorted())
                if (direction == 0) check(strokes.distinct() == (0..11).toList())
                inventory()
                check(stock.contentEquals(items) && ore.contentEquals(minerals))
            }

            val deep = excavate(1)
            cross(deep, 0)
            val wide = excavate(2)
            cross(wide, -1)
            cross(wide, 1)
            open(original)
            check(full.contentEquals(original) && page(Chandelier.PAGE)[3] == 5)
            checkpoint?.invoke(deep)
            return "UNDERTOW_JNI_PASS seed=38 floor=5 cuts=3,6 deep=32 west=14 east=14 " +
                "poses=12 wake=4 land=3 restore=1"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
