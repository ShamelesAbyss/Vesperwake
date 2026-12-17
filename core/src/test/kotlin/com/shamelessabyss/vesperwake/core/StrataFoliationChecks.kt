package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Compile beside StrataFoliation.kt and core sources; no Android graphics context needed. */
fun checkStrataFoliation() {
    val accent = StrataFoliation
    check(accent.INK ushr 24 <= 40)
    check(accent.MIN_TILE_PIXELS >= 17f)
    val groups = listOf(-250_024, -25, -2, -1, 0, 1, 2, 25, 250_024) + (-500..500)
    for (group in groups) {
        for (band in 1..2) {
            val column = (0..3).map { 4 * group + it }.single { accent.visibleAt(it, band) }
            val y = accent.depth(column, band)
            check(y - .10f > CaveStrata.depth(band))
            check(y + .10f < CaveStrata.depth(band + 1))
            check(y == accent.depth(column, band)) // resolution, view origin and time are not inputs
            check(accent.halfWidth(column, band) in 0.23f..0.36f)
            check(abs(accent.tilt(column, band)) < .10f)
            check(!accent.visibleAt(column, 0) && !accent.visibleAt(column, 3))
        }
    }
    for (first in -100..100) {
        val last = first + CaveStrata.MAX_COLUMNS - 1
        val total = (first..last).sumOf { column -> (1..2).count { accent.visibleAt(column, it) } }
        check(total <= 50)
    }
    println("Strata foliation: stable groups in signed world space, clear band boundaries, max 50 lenses per slice PASS")
}
