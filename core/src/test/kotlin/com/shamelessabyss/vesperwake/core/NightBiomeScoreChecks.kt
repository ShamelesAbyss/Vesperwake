package com.shamelessabyss.vesperwake.core

fun checkNightBiomeScore() {
    val fen=Moonwake.CLEAR_NIGHT
    val steppe=Moonwake.VITRIAL_HUSH
    check(RegionClimate.at(95)==Biome.LANTERNFEN && RegionClimate.at(96)==Biome.VITRIAL_STEPPE)
    check(Moonwake.atColumn(.55,Weather.CLEAR,95)==fen)
    check(Moonwake.atColumn(.55,Weather.CLEAR,96)==steppe)
    check(Moonwake.atColumn(.9299,Weather.CLEAR,96)==steppe)
    check(Moonwake.atColumn(.93,Weather.CLEAR,96)==Moonwake.QUIET)
    check(Moonwake.atColumn(.1399,Weather.CLEAR,96)==Moonwake.FIRST_COLOR)
    check(Moonwake.atColumn(.75,Weather.RAIN,96)==Moonwake.RAIN)
    check(Moonwake.atColumn(.75,Weather.RAIN,96,sheltered=true)==Moonwake.UNDER_STONE)
    check(Moonwake.atColumn(Double.NaN,Weather.CLEAR,96)==Moonwake.QUIET)
    check(Moonwake.from(.75,Weather.CLEAR)==Moonwake.from(.75,Weather.CLEAR,biome=Biome.LANTERNFEN))
    val clock=ShelterScoreStability()
    fun observe(tick:Long,x:Int)=clock.observe(tick,Moonwake.atColumn(.74,Weather.CLEAR,x))
    check(observe(0,95)==fen)
    for(i in 1L..48) check(observe(i,if(i%2L==0L) 95 else 96)==fen)
    for(i in 49L..71) {
        check(observe(i,96)==fen)
        check(observe(i,96)==fen)
    }
    check(observe(72,96)==steppe)
    for(i in 73L..94) check(observe(i,95)==steppe)
    for(i in 120L..142) check(observe(i,95)==steppe)
    check(observe(143,95)==fen)
    for(i in 144L..151) check(observe(i,96)==fen)
    check(clock.observe(152,Moonwake.RAIN)==Moonwake.RAIN)
    check(clock.observe(153,Moonwake.UNDER_STONE)==Moonwake.RAIN)
    check(clock.observe(154,Moonwake.FIRST_COLOR)==Moonwake.FIRST_COLOR)
    check(observe(155,96)==steppe)
    check(clock.observe(156,Moonwake.QUIET)==Moonwake.QUIET)
    check(observe(157,95)==fen)
    println("NIGHT_BIOME_SCORE_PASS: true Fen/Steppe boundary, 24 fixed ticks both ways, rain/dawn/quiet precedence")
}
