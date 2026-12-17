package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.sign

object CenteredAxisChecks {
    fun run() {
        fun legacy(raw: Double, flat: Double): Double {
            if (!raw.isFinite()) return 0.0
            val value = raw.coerceIn(-1.0, 1.0)
            val deadZone = flat.takeIf { it.isFinite() }?.coerceIn(.14, .50) ?: .18
            return if (abs(value) <= deadZone) 0.0 else (value - sign(value) * deadZone) / (1.0 - deadZone)
        }
        for (flat in listOf(-2.0, 0.0, .05, .14, .18, .5, 1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            for (i in -200..200) {
                val raw = i / 100.0
                check(CenteredAxis.normalize(raw, -1.0, 1.0, flat) == legacy(raw, flat))
            }
        }
        check(CenteredAxis.normalize(0.0, -2.0, 4.0, .2) == 0.0)
        check(CenteredAxis.normalize(4.0, -2.0, 4.0, .2) == 1.0)
        check(CenteredAxis.normalize(-2.0, -2.0, 4.0, .2) == -1.0)
        check(CenteredAxis.normalize(8.0, -2.0, 4.0, .2) == 1.0)
        check(CenteredAxis.normalize(-8.0, -2.0, 4.0, .2) == -1.0)
        check(CenteredAxis.normalize(1.0, -2.0, 4.0, .2) == (.25 - .14) / (1.0 - .14))
        check(CenteredAxis.normalize(-1.0, -2.0, 4.0, .2) == (-.5 + .14) / (1.0 - .14))
        // Both displacement and hardware flat scale together; standard pads retain exact behavior.
        for (scale in listOf(.5, 2.0, 4.0, 128.0)) for (i in -100..100) {
            val value = i / 100.0
            check(abs(CenteredAxis.normalize(value * scale, -scale, scale, .18 * scale) -
                CenteredAxis.normalize(value, -1.0, 1.0, .18)) < 1e-12)
        }
        for ((minimum, maximum) in listOf(-2.0 to 4.0, -128.0 to 64.0, -.5 to .75)) {
            var prior = -1.0
            for (i in -200..200) {
                val raw = i / 10.0
                val value = CenteredAxis.normalize(raw, minimum, maximum, .2)
                check(value.isFinite() && value in -1.0..1.0 && value >= prior)
                check(value == -CenteredAxis.normalize(-raw, -maximum, -minimum, .2))
                prior = value
            }
        }
        for (invalid in listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) {
            check(CenteredAxis.normalize(invalid, -1.0, 1.0, .18) == 0.0)
            check(CenteredAxis.normalize(.5, invalid, 1.0, .18) == 0.0)
            check(CenteredAxis.normalize(.5, -1.0, invalid, .18) == 0.0)
        }
        for ((minimum, maximum) in listOf(0.0 to 1.0, -1.0 to 0.0, -.1 to 1.0,
            -1.0 to .1, 1.0 to -1.0, 0.0 to 0.0)) {
            check(CenteredAxis.normalize(.5, minimum, maximum, .18) == 0.0)
        }
        check(CenteredAxis.normalize(Double.MAX_VALUE, -.5, .5, .18) == 1.0)
        check(CenteredAxis.normalize(-Double.MAX_VALUE, -.5, .5, .18) == -1.0)
        check(CenteredAxis.normalize(Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, .18) == 1.0)
        println("CENTERED_AXIS_PASS exact unit-range legacy parity, raw-unit flat scaling, asymmetric ranges, bounds, monotonicity and invalid metadata")
    }
}
