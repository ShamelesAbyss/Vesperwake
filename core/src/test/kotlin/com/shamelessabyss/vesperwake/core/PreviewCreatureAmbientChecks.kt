// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core
import kotlin.math.abs

fun main() {
    val moss = Sighting(0L, Species.MOSSKIPPER, -75, 26, Intent.FORAGE)
    val glass = Sighting(0L, Species.GLASSBACK, 3, 1, Intent.GUARD)
    fun leaf(s: Sighting, t: Long, f: Float = 0f) =
        PreviewCreatureAmbient.leafDegrees(s, t, f, moving = false, motionAllowed = true)
    fun shell(s: Sighting, t: Long, f: Float = 0f) =
        PreviewCreatureAmbient.mantleLiftTiles(s, t, f, moving = false, motionAllowed = true)

    check(leaf(moss, 0L) == -4f && leaf(moss, 20L) == 0f && leaf(moss, 40L) == 4f)
    check(shell(glass, 0L) == 0f && shell(glass, 28L) == 1f / 128f && shell(glass, 56L) == 1f / 64f)
    check(leaf(moss.copy(id = 2L), 0L) != leaf(moss, 0L))
    check(shell(glass.copy(id = 3L), 0L) != shell(glass.copy(id = 1L), 0L))
    for (id in longArrayOf(Long.MIN_VALUE, -1L, 0L, 1L, Long.MAX_VALUE)) {
        for (t in -113L..113L) {
            val a = moss.copy(id = id)
            val b = glass.copy(id = id)
            check(leaf(a, t, .37f) in -4f..4f && shell(b, t, .37f) in 0f..(1f / 64f))
            check(leaf(a, t, .37f) == leaf(a, t + 80, .37f))
            check(shell(b, t, .37f) == shell(b, t + 112, .37f))
            check(abs(leaf(a, t, 1f) - leaf(a, t + 1)) < .0001f)
            check(abs(shell(b, t, 1f) - shell(b, t + 1)) < .0001f)
        }
        check(leaf(moss.copy(id = id), Long.MIN_VALUE).isFinite())
        check(shell(glass.copy(id = id), Long.MAX_VALUE).isFinite())
    }
    for (f in floatArrayOf(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) {
        check(leaf(moss, 10L, f) == 0f && shell(glass, 10L, f) == 0f)
    }
    check(leaf(glass, 15L) == 0f && shell(moss, 15L) == 0f)
    check(leaf(moss.copy(intent = Intent.FLEE), 15L) == 0f)
    check(shell(glass.copy(intent = Intent.WARN), 15L) == 0f)
    check(PreviewCreatureAmbient.leafDegrees(moss, 15L, 0f, moving = true, motionAllowed = true) == 0f)
    check(PreviewCreatureAmbient.mantleLiftTiles(glass, 15L, 0f, moving = false, motionAllowed = false) == 0f)
    println("PREVIEW_CREATURE_AMBIENT_HOST_PASS: deterministic phases, bounded offsets and neutral busy/reduced modes")
}
