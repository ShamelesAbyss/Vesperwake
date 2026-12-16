package com.shamelessabyss.vesperwake.core

/** At most one short supplemental card; no fresh prose or allocations while resolving a page. */
object MechanicsJournal {
    private val ring=JournalPage(
        "The Bell Below",
        "Three well-timed guards quiet the bell. Taking cover avoids a pulse but does not quiet it.",
        "In its clear horizontal lane, release Guard if held, then tap it at “Guard now.” You can move while aiming. Step out of the lane or put solid rock between you and the bell to avoid a pulse."
    )
    private val firstLamp=JournalPage(
        "Listen at a placed lamp",
        "The Bell Below is an optional local trial, not a natural landmark.",
        "In a safe, clear passage, choose The Bell Below, aim sideways at a nearby lumen lamp you placed, and press Use. Move out of the lane or take cover if you miss the warning."
    )
    private val arch=JournalPage(
        "Reading a Chime Arch",
        "This Vitrial Steppe roof has natural lumen between two stone shoulders.",
        "Get directly beneath the lumen in its two-row opening. A lamp placed in ordinary rock does not count; the opening must still be clear."
    )

    fun insert(trial:BellView?,nearby:FieldLandmark?,placedLampThisVisit:Boolean):JournalPage? =
        when {
            trial?.state==BellState.TELLS || trial?.state==BellState.STAGGERED ||
                trial?.state==BellState.BLOCKED || trial?.state==BellState.DODGED ||
                trial?.state==BellState.HIT -> ring
            nearby?.kind==LandmarkKind.CHIME_ARCH -> arch
            placedLampThisVisit -> firstLamp
            else -> null
        }
}
