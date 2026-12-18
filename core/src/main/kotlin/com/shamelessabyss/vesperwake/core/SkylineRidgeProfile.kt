// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.sin

/** Tileable normalized horizon profile; no runtime allocations or simulation state. */
object SkylineRidgeProfile {
    const val STEPS = 64
    const val LAYERS = 3

    fun height(biome: BiomeSkyline, layer: Int, knot: Int): Float {
        val u = 2.0 * PI * Math.floorMod(knot, STEPS) / STEPS
        val phase = .62 + layer * 1.41
        val relief = if (biome == BiomeSkyline.LANTERNFEN) {
            .024 * sin(u + phase) + .012 * sin(2 * u - phase * .6) + .005 * sin(5 * u + phase * .37)
        } else {
            // Windglass shelves: periodic triangular crests on a broad silhouette.
            .021 * sin(u + phase) + .015 * sin(3 * u - phase * .7) +
                .008 * (2.0 / PI) * asin(sin(5 * u + phase * .29))
        }
        return (.358 + layer * .102 + relief).toFloat()
    }
}
