package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

fun checkNewSpawn() {
    for(seed in (-512L..511L).toList() + 237019L) {
        val world=Sandbox.begin(seed)
        val start=world.x
        check(abs(start)<=48.5)
        val twin=Sandbox.begin(seed)
        check(world.encode().contentEquals(twin.encode()))
        repeat(40) { world.tick() }
        repeat(7) { world.tick(Input(move=1)) }
        check(world.x-start>.70)
        repeat(14) { world.tick(Input(move=-1)) }
        check(start-world.x>.70)
        check(Sandbox.decode(world.encode()).x==world.x)
    }
    val prior=Sandbox(237019)
    check(Sandbox.decode(prior.encode()).x==prior.x)
    println("Natural launch footing: movement on 1,025 seeds; historical save positions retained")
}
