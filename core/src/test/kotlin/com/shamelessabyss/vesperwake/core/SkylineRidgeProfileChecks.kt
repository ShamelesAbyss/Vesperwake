// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

fun main() {
    var checked = 0
    for (biome in BiomeSkyline.entries) for (layer in 0 until SkylineRidgeProfile.LAYERS) for (knot in -512..512) {
        val height = SkylineRidgeProfile.height(biome, layer, knot)
        check(height.toBits() == SkylineRidgeProfile.height(biome, layer, knot + SkylineRidgeProfile.STEPS).toBits())
        check(height in .30f.. .62f)
        check(abs(SkylineRidgeProfile.height(biome, layer, knot + 1) - height) < .010f)
        if (layer < SkylineRidgeProfile.LAYERS - 1) {
            check(SkylineRidgeProfile.height(biome, layer + 1, knot) - height > .05f)
        }
        checked++
    }
    check(SkylineRidgeProfile.height(BiomeSkyline.LANTERNFEN, 0, 0) !=
        SkylineRidgeProfile.height(BiomeSkyline.VITRIAL_STEPPE, 0, 0))
    println("EIDOLITH_SKYLINE_PERIODIC_PASS: $checked knots, exact periods and positive layer separation")
}
