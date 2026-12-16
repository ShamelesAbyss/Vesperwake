package com.shamelessabyss.vesperwake.core

fun checkEncounter() {
    val wolf=Sighting(1L,Species.GLASSBACK,0,8,Intent.WARN)
    val actors=listOf(wolf)
    fun tick(e:GlassbackEncounter,i:Long,x:Double=.5,guard:Boolean=false,list:List<Sighting> = actors)= e.step(i,x,7.5,list,guard)
    val end=GlassbackEncounter.TELL
    val dodger=GlassbackEncounter()
    check(tick(dodger,0)==EncounterEvent.TELEGRAPH)
    val ring=dodger.warning
    for(i in 1L until end) check(tick(dodger,i,2.0)==EncounterEvent.NONE && dodger.resolve==3 && dodger.warning==ring)
    check(tick(dodger,end,2.0)==EncounterEvent.DODGE && dodger.resolve==3)
    check(tick(dodger,end)==EncounterEvent.NONE)
    val guard=GlassbackEncounter()
    check(tick(guard,0)==EncounterEvent.TELEGRAPH)
    for(i in 1L..34) check(tick(guard,i)==EncounterEvent.NONE)
    check(tick(guard,35,guard=true)==EncounterEvent.STAGGER && guard.warning==null && guard.resolve==3)
    val vanish=GlassbackEncounter(); tick(vanish,0)
    check(tick(vanish,1,list=emptyList())==EncounterEvent.CANCELED)
    val gap=GlassbackEncounter(); tick(gap,0)
    check(tick(gap,end)==EncounterEvent.CANCELED && gap.resolve==3)
    val health=GlassbackEncounter()
    var hits=0; var exhaust=-1L
    for(i in 0L..650) {
        val event=tick(health,i,guard=true)
        if(event==EncounterEvent.HIT) hits++
        if(event==EncounterEvent.EXHAUSTED) { hits++; exhaust=i; break }
    }
    check(hits==3 && exhaust>=0 && health.isExhausted)
    for(i in exhaust+1 until exhaust+180) check(tick(health,i)==EncounterEvent.NONE)
    check(tick(health,exhaust+180)==EncounterEvent.RECOVERED && health.resolve==3)
    println("Glassback: fixed warning, dodge, parry, missed-tick cancellation and recovery passed")
}
