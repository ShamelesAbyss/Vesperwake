package com.shamelessabyss.vesperwake.core

fun main() {
    for (seed in -256L..255L) {
        val a = Sandbox(seed); val b = Sandbox(seed)
        for (x in listOf(-65,-64,-33,-32,-1,0,31,32,63,64)) for (y in -5..128)
            check(a.tile(x,y) == b.tile(x,y))
        repeat(40) { a.tick(); b.tick() }
        val grounded = a.y
        a.tick(Input(jump = true)); b.tick(Input(jump = true))
        check(a.y < grounded)
        check(a.encode().contentEquals(b.encode()))
        val turf = (0..20).first { a.tile(0,it) == Tile.MOSS }
        check(!a.mine(200,200)); check(a.mine(0,turf)); check(a.tile(0,turf) == Tile.AIR)
        check(a.count(Tile.MOSS) == 1); check(!a.place(0,a.y.toInt(),Tile.MOSS))
        check(a.place(1,turf-2,Tile.MOSS)); check(a.count(Tile.MOSS) == 0)
        val saved = a.encode(); val restored = Sandbox.decode(saved)
        check(saved.contentEquals(restored.encode()))
        repeat(100) {
            val i = Input(move = it % 3 - 1, jump = it % 7 == 0)
            a.tick(i); restored.tick(i)
        }
        check(a.encode().contentEquals(restored.encode()))
        val corrupt = saved.clone(); corrupt[10] = (corrupt[10].toInt() xor 1).toByte()
        check(runCatching { Sandbox.decode(corrupt) }.exceptionOrNull() is IllegalArgumentException)
        check(runCatching { Sandbox.decode(saved.copyOf(saved.size-1)) }.exceptionOrNull() is IllegalArgumentException)
    }
    checkCrafting()
    checkEnvironment()
    checkWildlife()
    checkViewport()
    checkAudio()
    checkMining()
    checkLantern()
    checkEncounter()
    checkRecovery()
    checkLightWindow()
    checkTrailmarks()
    checkSurveyLine()
    checkNewSpawn()
    checkMobileInput()
    checkToolRay()
    checkAutoHop()
    checkHotbar()
    checkCamp()
    checkMoonwake()
    checkFieldJournal()
    checkBiomeSkyline()
    checkCaveFrontier()
    checkLumenEcho()
    checkVisualThermals()
    checkFieldLandmarks()
    checkMirrorMoths()
    checkCaveStrata()
    checkTwoLights()
    checkNaturalEconomy()
    checkWorldSlots()
    println("512 seeds passed deterministic terrain, boundaries, jump, mining, placement, replay and corruption checks")
}
