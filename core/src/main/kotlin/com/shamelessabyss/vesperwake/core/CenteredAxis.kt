package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.sign

/** Zero-centered joystick/hat axes only; all arguments use the same reported raw units. */
object CenteredAxis {
    fun normalize(raw: Double, minimum: Double, maximum: Double, flat: Double): Double {
        if (!raw.isFinite() || !minimum.isFinite() || !maximum.isFinite() ||
            minimum >= -.1 || maximum <= .1) return 0.0
        // Preserve a real zero; an asymmetric signed range is not centered at its midpoint.
        val extent = if (raw < 0.0) -minimum else maximum
        val normalized = (raw / extent).coerceIn(-1.0, 1.0)
        val deadZone = (flat / extent).takeIf { it.isFinite() }?.coerceIn(.14, .50) ?: .18
        return if (abs(normalized) <= deadZone) 0.0
            else (normalized - sign(normalized) * deadZone) / (1.0 - deadZone)
    }
}
