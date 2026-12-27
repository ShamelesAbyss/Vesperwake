// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Presentation only. Unsupported choices retain the shipped colour.
 * Neither control touches lights, weather tests, hit feedback or the cost ceiling. */
internal object SurfaceAtmosphere {
    val rainLabels=listOf("Soft","Muted","Original")
    val mistLabels=listOf("Off","Half","Original")

    // Original streak alpha is 102/255. Retain a visible rainfall cue even
    // with soft ink. Reduce motion still decides whether to emit any drops.
    fun rainTint(level:Int):Int=when(level) {
        0 -> 0x298cbbde
        1 -> 0x478cbbde
        else -> 0x668cbbde
    }

    // Scale after the continuous region and depth fade. Halving a nearly
    // transparent edge must never raise its opacity or change its RGB.
    fun mistTint(tint:Int,level:Int):Int=when(level) {
        0 -> tint and 0x00ffffff
        1 -> (tint and 0x00ffffff) or ((tint ushr 25) shl 24)
        else -> tint
    }
}
