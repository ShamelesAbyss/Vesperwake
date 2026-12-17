package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

/** Two measured, per-expedition moments. No rewards, persistence or inventory changes. */
class TwoLightsChallenge {
    var page=initialPage; private set
    private fun updatePage() {
        page=JournalPage(TITLE,
            if(complete) COMPLETE else "${if(lanternPerchReached) "✓" else "○"} Lantern Perch  ${if(chimeArchReached) "✓" else "○"} Chime Arch",
            "This record is for the current play session.\n$FEN\n$STEPPE")
    }
    var lanternPerchReached: Boolean = false
        private set
    var chimeArchReached: Boolean = false
        private set
    val complete:Boolean get() = lanternPerchReached && chimeArchReached

    /**
     * Call after the existing rest action succeeds, not just when its button is shown.
     * This method also independently checks the player is at the live structure.
     */
    fun recordCampRest(world:Sandbox,campX:Int,campY:Int):Boolean {
        if(lanternPerchReached || world.landmarkAt(campX,campY)?.kind!=LandmarkKind.LANTERN_PERCH ||
            !world.canRestAtCamp(campX,campY)) return false
        lanternPerchReached=true; updatePage()
        return true
    }

    /** Call after simulation movement. The avatar must fit within the arch's two clear rows. */
    fun samplePosition(world:Sandbox):Boolean {
        if(chimeArchReached) return false
        val x=floor(world.x).toInt()
        // An upright player fitting the opening has one unambiguous candidate roof row.
        val roof=floor(world.y-.72).toInt()-1
        val vertical=world.y-roof
        if(vertical !in 1.72..2.28 || world.x-x !in .28.. .72 ||
            world.landmarkAt(x,roof)?.kind!=LandmarkKind.CHIME_ARCH) return false
        chimeArchReached=true; updatePage()
        return true
    }

    companion object {
        const val TITLE="The Two Lights"
        const val FEN="Lanternfen: build a moss-and-stone camp, mount lumen over the stone, and rest there."
        const val STEPPE="Vitrial Steppe: find exposed Lumen between two stone shoulders. Approach from the side so the arch stays intact. Mine a separate Lumen deposit to light your camp."
        const val COMPLETE="You rested under a light you built and stood beneath one the world left for you."
        val initialPage=JournalPage(TITLE,"○ Lantern Perch  ○ Chime Arch","This record is for the current play session.\n$FEN\n$STEPPE")
    }
}
