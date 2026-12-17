package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

object SteppeTuftSwayChecks {
    fun run() {
        val sample = SteppeTuftSway.angleDegrees(17L, 0.35, -117, 4, 2, enabled = true)
        check(sample == SteppeTuftSway.angleDegrees(17L, 0.35, -117, 4, 2, enabled = true))
        check(sample == SteppeTuftSway.angleDegrees(17L + SteppeTuftSway.PERIOD_TICKS, 0.35, -117, 4, 2, enabled = true))
        check(abs(sample) <= SteppeTuftSway.MAX_ANGLE_DEGREES.toFloat())
        check(SteppeTuftSway.angleDegrees(17L, 0.35, -117, 4, 2, enabled = false) == 0f)
        check(SteppeTuftSway.angleDegrees(17L, Double.NaN, -117, 4, 2, enabled = true) ==
            SteppeTuftSway.angleDegrees(17L, 0.0, -117, 4, 2, enabled = true))
        check(SteppeTuftSway.angleDegrees(17L, 0.35, -117, 4, -1, enabled = true) == 0f)
        check(SteppeTuftSway.angleDegrees(-1L, 0.35, -117, 4, 2, enabled = true) == 0f)
        for (tick in 0L..(SteppeTuftSway.PERIOD_TICKS * 3L)) {
            for (variant in 0..3) {
                val angle = SteppeTuftSway.angleDegrees(tick, 0.5, 131, 4, variant, enabled = true)
                check(angle.isFinite() && abs(angle) <= SteppeTuftSway.MAX_ANGLE_DEGREES.toFloat())
            }
        }
        println("STEPPE_TUFT_SWAY_PASS: stable world-clock cycle, bounded lean, malformed/disabled static fallback")
    }
}
