package com.shamelessabyss.vesperwake.core

fun checkShelterScoreStability() {
    val s=ShelterScoreStability()
    check(s.observe(0,Moonwake.CLEAR_NIGHT)==Moonwake.CLEAR_NIGHT)
    // Actual day/weather selector proposes these states; the admission never changes the weather itself.
    val exposed=Moonwake.from(.5,Weather.RAIN,sheltered=false)
    val roof=Moonwake.from(.5,Weather.RAIN,sheltered=true)
    check(exposed==Moonwake.RAIN && roof==Moonwake.UNDER_STONE)
    for(t in 1L..90) check(s.observe(t,if(t%2L==0L) exposed else roof)==exposed)
    for(t in 91L..113) {
        check(s.observe(t,roof)==exposed)
        check(s.observe(t,roof)==exposed)
    }
    check(s.observe(114,roof)==roof)
    for(t in 115L..135) check(s.observe(t,exposed)==roof)
    // Advancing a deadline via missing observations cannot establish shelter/open stability.
    for(t in 500L..522) check(s.observe(t,exposed)==roof)
    check(s.observe(523,exposed)==exposed)
    for(t in 524L..530) check(s.observe(t,roof)==exposed)
    for(t in 2L..24) check(s.observe(t,roof)==exposed)
    check(s.observe(25,roof)==roof)
    check(s.observe(26,Moonwake.FIRST_COLOR)==Moonwake.FIRST_COLOR)
    check(s.observe(27,roof)==exposed) // entering rain starts exposed until shelter is proven anew
    println("SHELTER_SCORE_STABILITY_PASS flicker, exact 24 ticks each direction, duplicates, gaps, rewind, dry immediate")
}
