package com.shamelessabyss.vesperwake.core

/** Compile beside MoonVeilGeometry.kt; no Android graphics context is necessary. */
fun verifyMoonVeilGeometry() {
    val veil = MoonVeilGeometry
    check(veil.opacity(0f) == 32)
    check(veil.opacity(.46f) == 0 && veil.opacity(1f) == 0)
    check(veil.opacity(Float.NaN) == 0 && veil.opacity(Float.POSITIVE_INFINITY) == 0)
    check((0..99).all { veil.opacity(it / 100f) >= veil.opacity((it + 1) / 100f) })
    for (fen in listOf(false, true)) {
        for (band in 0 until veil.BANDS) {
            var previousX = -1f
            for (step in 0..veil.STEPS) {
                val t = step.toFloat() / veil.STEPS
                val x = veil.x(band, t)
                check(x > previousX && x in 0.039f..0.631f)
                previousX = x
                val top = veil.y(fen, band, t, false)
                val bottom = veil.y(fen, band, t, true)
                check(top in 0.02f..0.30f && bottom in top..0.30f)
                if (step == 0 || step == veil.STEPS) check(top == bottom)
                if (band > 0) {
                    val upperStart = veil.x(band - 1, 0f)
                    val upperEnd = veil.x(band - 1, 1f)
                    val upperT = (x - upperStart) / (upperEnd - upperStart)
                    if (upperT in 0f..1f) check(veil.y(fen, band - 1, upperT, true) < top) {
                        "Adjacent hems touch in biome=$fen band=$band t=$t"
                    }
                }
            }
        }
    }
    check(veil.y(true, 0, .5f, false) != veil.y(false, 0, .5f, false))
    println("Moon veil: opacity budget, sky bounds, closed hems and both biome profiles PASS")
}
