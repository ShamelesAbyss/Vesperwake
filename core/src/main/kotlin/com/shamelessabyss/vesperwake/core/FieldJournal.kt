package com.shamelessabyss.vesperwake.core

data class JournalPage(val title:String,val observed:String,val actionHint:String)
data class SurveyFacts(
    val ownsPick:Boolean,
    val successfulLampPlacementThisVisit:Boolean,
    val liveSurveyBearing:String?,
)

object FieldJournal {
    val controls=JournalPage("Working the ground",
        "Aimed tools affect the tile under the reticle.",
        "Aim and hold Use in Mine mode. Keep the reticle on the same block until it breaks. To build, select a hotbar material, aim at an empty tile, then press Use.")
    fun pages(f:SurveyFacts):List<JournalPage> = buildList {
        add(controls)
        if(f.ownsPick) add(JournalPage("Mossbound pick",
            "Your Mossbound pick is still in your kit.",
            "Aim and mine as before. It breaks earth, stone, and lumen faster."))
        if(f.successfulLampPlacementThisVisit) add(JournalPage("A light to come back to",
            "You placed a lumen light on this visit.",
            "Place another light beside a stone alcove to look for the old survey line."))
        if(!f.liveSurveyBearing.isNullOrBlank()) add(JournalPage("The First Survey Line",
            f.liveSurveyBearing,
            "Follow the bearing while the light and ore are still there."))
    }
}
