package com.shamelessabyss.vesperwake.core

fun checkLightWindow() {
    fun ground(world: Sandbox, x: Int) = (1..18).first { world.tile(x, it) == Tile.MOSS }
    val seed = (0L..1024L).first { Sandbox(it).weatherAt(1) == Weather.RAIN }
    val world = Sandbox(seed)
    repeat(30) { world.tick() }
    val cache = CaveLightWindow()
    fun sample() = cache.sample(world, -16, -4, 32, 32)
    val first = sample()
    repeat(480) { check(sample() === first) }
    val originalEpoch = world.terrainEpoch
    check(!world.mine(1000, 1000) && world.terrainEpoch == originalEpoch && sample() === first)
    val soil = ground(world, 1)
    check(world.workMine(1, soil) == MineResult.MINED && world.terrainEpoch == originalEpoch + 1)
    val mined = sample()
    check(mined !== first && sample() === mined)
    repeat(30) { world.tick() }
    check(world.tile(1, soil) == Tile.MOSS && world.terrainEpoch == originalEpoch + 2)
    val grown = sample()
    check(grown !== mined)
    val reference = CaveLight.sample(world, -16, -4, 32, 32,clockTicks=world.clockTicks)
    for (y in -4..27) for (x in -16..15) check(grown.at(x,y) == reference.at(x,y))
    check(cache.sample(world, -16, -4, 31, 32) !== grown)
    val reloaded = Sandbox.decode(world.encode())
    check(cache.sample(reloaded, -16, -4, 32, 32) !== grown)
    val still = sample()
    repeat(12) { world.tick(Input(jump = true)) }
    check(sample() !== still)
}
