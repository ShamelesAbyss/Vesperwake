package com.shamelessabyss.vesperwake.core
fun checkMechanicsJournal() {
    val arch=FieldLandmark(101,15,LandmarkKind.CHIME_ARCH)
    check(MechanicsJournal.insert(null,null,false)==null)
    check(MechanicsJournal.insert(null,arch,true)?.title=="Reading a Chime Arch")
    check(MechanicsJournal.insert(null,null,true)?.title=="Listen at a placed lamp")
    check(MechanicsJournal.insert(BellView(BellState.QUIET),null,false)==null)
    val visible=MechanicsJournal.insert(BellView(BellState.TELLS,guardWindow=true),arch,true)
    check(visible?.title=="The Bell Below")
    check(visible!!.actionHint.contains("release Guard") && visible.actionHint.contains("move while aiming"))
    check(MechanicsJournal.insert(BellView(BellState.BLOCKED),null,false)===visible)
    println("Mechanics Journal PASS: six priority, existence and reuse checks")
    val shelter=checkNotNull(MechanicsJournal.afterEncounter(EncounterEvent.COVERED))
    check(shelter.title=="Where Stone Stands" && shelter.observed.contains("ordinary Glassback"))
    check(MechanicsJournal.afterEncounter(EncounterEvent.COVERED)===shelter)
    for(event in EncounterEvent.entries.filter{it!=EncounterEvent.COVERED})
        check(MechanicsJournal.afterEncounter(event)==null)

}
