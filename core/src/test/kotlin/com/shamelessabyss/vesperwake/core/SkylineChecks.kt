package com.shamelessabyss.vesperwake.core

fun checkBiomeSkyline(){
    for(b in BiomeSkyline.entries) for(layer in 0..1) {
        check(b.points(layer)==13)
        repeat(b.points(layer)) { i -> check(b.y(layer,i) in .47f.. .79f) }
    }
    check((0..12).count{BiomeSkyline.LANTERNFEN.y(1,it)!=BiomeSkyline.VITRIAL_STEPPE.y(1,it)}>=10)
    val steppe=BiomeSkyline.VITRIAL_STEPPE
    check(steppe.y(1,3)<.60f && steppe.y(1,10)<.60f)
    check((0..12).all{BiomeSkyline.LANTERNFEN.y(1,it)>=.65f})
    println("Biome Skyline: PASS (two distinct bounded stationary profiles)")
}

