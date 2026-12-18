// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Optional preview projection. Does not generate sightings, move feet, or drive combat tell timing. */
object PreviewCreatureAmbient {
    fun leafDegrees(animal: Sighting, tick: Long, fraction: Float, moving: Boolean, motionAllowed: Boolean): Float {
        if (!motionAllowed || moving || !fraction.isFinite() ||
            animal.species != Species.MOSSKIPPER || animal.intent != Intent.FORAGE) return 0f
        return 4f * (2f * breath(animal.id, tick, fraction, 80) - 1f)
    }

    fun mantleLiftTiles(animal: Sighting, tick: Long, fraction: Float, moving: Boolean, motionAllowed: Boolean): Float {
        if (!motionAllowed || moving || !fraction.isFinite() ||
            animal.species != Species.GLASSBACK || animal.intent != Intent.GUARD) return 0f
        return breath(animal.id, tick, fraction, 112) / 64f
    }

    private fun breath(id: Long, tick: Long, fraction: Float, period: Int): Float {
        val offset = Math.floorMod(id, period.toLong()).toInt() * 17
        val phase = (Math.floorMod(tick, period.toLong()).toInt() + offset) % period
        val t = (phase + fraction.coerceIn(0f, 1f)) / (period / 2f)
        val triangle = if (t <= 1f) t else 2f - t
        return triangle * triangle * (3f - 2f * triangle)
    }
}
