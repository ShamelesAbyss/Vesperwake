// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.SurveyorFlight
import com.shamelessabyss.vesperwake.core.SurveyorStride
import kotlin.math.abs

/** Branch from the earned Siltbell checkpoint. Walk west, clear the channel,
 * turn on the high bank and run east back into the wash. No slot writes. */
internal object FordJourney {
    fun verify(runner: Instrumentation, full: ByteArray): String {
        val rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val original = full.copyOf()
            var sid = rt.worldDecode(full)
            check(sid > 0 && original.contentEquals(rt.worldEncode()))
            fun page(id: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, id, 0, RootsPanel.QUERY, it) == 0)
            }
            val pan = page(Chandelier.PAGE)
            check(pan.slice(0..3) == listOf(0x53494c31, -131, 1, 5) &&
                pan.slice(8..10) == listOf(1000, 1000, 2))
            val initial = page(Fordlight.PAGE)
            check(initial[0] == 0x464f5231 && initial[1] == -133 && initial[2] == 0 &&
                initial[3] >= 250 && initial[12] == 1)
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(ore) && ore[1] == 2)
            val start = meta[0]
            val hero = Sandbox(38)
            val stride = SurveyorStride()
            val flight = SurveyorFlight()
            val beats = mutableSetOf<Int>()
            for (i in 0..95) {
                val jump = i == 30
                val axis = if (i < 65) -1.0 else 1.0
                if (i > 0) check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
                check(meta[0] == start + i)
                val grounded = if (i == 0) initial[12] == 1 else meta[2] and 1L != 0L
                val dx = if (i == 0) 0.0 else pose[0] - hero.x
                val dy = if (i == 0) 0.0 else pose[1] - hero.y
                // Feed the normal pose readers only completed Rust samples.
                hero.applyAuthoritativeMotion(pose[0], pose[1], pose[2], jump, grounded, meta[0])
                stride.observe(hero, false)
                val air = flight.observe(hero)
                val water = page(Fordlight.PAGE)
                val contact = page(96)
                check(contact[16] == 0 && contact[17] == 0 && contact[20] == 0 && contact[27] == 0)
                val kit = RootsPanel(0, page(1), IntArray(0), IntArray(0), ford = Fordlight.read(water))
                check(!kit.dead)
                val settling = air == SurveyorFlight.Pose.LAND && (dx == 0.0 || flight.landingAge <= 1)
                val body = HeroStride.layer(TrailPose.NORMAL, kit, grounded, false, dx, stride.phase,
                    1.0, meta[0], true, settling, null)
                val base = Arcfall.layer(body, kit, air, flight.landingAge, dy, true)
                val drawn = kit.ford?.layer(base, hero.x, hero.y, grounded, dx, dy,
                    stride.phase, 1.0, meta[0]) ?: base
                when (i) {
                    0 -> check(drawn.wadeStep in 8..9)
                    in 1..29 -> {
                        check(grounded && water[12] == 1 && water[6] == 1 && abs(dx + .068) < 1e-8)
                        check(drawn.wadeStep in 0..7)
                        beats.add(drawn.wadeStep)
                    }
                    in 30..32 -> check(!grounded && dy < 0 && drawn == TrailPose.WATER_RISE)
                    in 33..57 -> check(!grounded && base.airborne && !drawn.wading)
                    58 -> check(grounded && drawn == TrailPose.LAND_TOUCH)
                    in 65..82 -> check(grounded && abs(dx - .11) < 1e-8 && water.all { it == 0 } &&
                        drawn.gait && drawn == base)
                    // The first ripples on the return are too shallow for drag.
                    in 85..88 -> check(water[3] in 1..249 && water[6] == 0 && kit.ford == null &&
                        !grounded && drawn.airborne && abs(dx - .11) < 1e-8)
                    in 89..91 -> check(!grounded && dy > 0 && drawn == TrailPose.WATER_FALL)
                    92 -> check(grounded && drawn == TrailPose.LAND_TOUCH)
                    in 94..95 -> check(grounded && abs(dx - .068) < 1e-8 && drawn.wadeStep in 0..7)
                }
            }
            check(beats.size == 8)
            val after = IntArray(6)
            val minerals = IntArray(4)
            check(rt.worldReadSnapshot(pose, after, meta) == 0 && stock.contentEquals(after))
            check(rt.worldMineralState(minerals) && ore.contentEquals(minerals))
            sid = rt.worldDecode(full)
            check(sid > 0 && original.contentEquals(full) && original.contentEquals(rt.worldEncode()))
            check(pan.contentEquals(page(Chandelier.PAGE)) && initial.contentEquals(page(Fordlight.PAGE)))
            return "FORD_JNI_PASS seed=38 bank=-131,1 wet=1 jump=1 dry=1 restore=1"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
