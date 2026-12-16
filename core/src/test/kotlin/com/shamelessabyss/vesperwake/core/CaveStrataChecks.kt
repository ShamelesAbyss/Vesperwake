package com.shamelessabyss.vesperwake.core
fun checkCaveStrata() {
    check((1..CaveStrata.BANDS).all { CaveStrata.depth(it)>CaveStrata.depth(it-1) })
    for(seed in listOf(-1L,1L,Long.MAX_VALUE)) {
        val w=Sandbox.begin(seed)
        val before=w.encode()
        val copy=Sandbox.decode(before)
        val cache=StrataWindow()
        val strip=checkNotNull(cache.sample(w,-12,23))
        check(cache.sample(copy,-12,23)===strip)
        check(cache.sample(copy,-11,23)!==strip)
        check(cache.sample(copy,Int.MAX_VALUE,23)==null)
        for(i in 0 until strip.columns) check(strip.elevation(i)==w.groundDatum(i-12))
        for(x in -194..194) {
            val datum=w.groundDatum(x)
            check(w.tile(x,datum)==Tile.MOSS && w.tile(x,datum-1)==Tile.AIR)
            check(copy.groundDatum(x)==datum)
        }
        check(before.contentEquals(w.encode()))
    }
    for(band in 0 until CaveStrata.BANDS)
        check(CaveStrata.color(Biome.LANTERNFEN,band)!=CaveStrata.color(Biome.VITRIAL_STEPPE,band))
    println("Cave Strata PASS: 3 seeds x 389 real datum columns; save read unchanged, both biome bands distinct")
}
