package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MaterialInspection
import com.shamelessabyss.vesperwake.core.Tile

/** Additional one-copy recipe context from the captured pack, never a queue or a reservation. */
internal object RecipeRequirementText {
    private fun name(tile:Tile)=tile.name.lowercase().replaceFirstChar{it.uppercase()}

    fun lines(link:MaterialInspection.RecipeLink,inspected:Tile):List<String> {
        val need=link.requirements
        if(need.alreadyOwned) return emptyList()
        return buildList {
            if(need.missing.isNotEmpty()) {
                val ingredients=need.missing.joinToString(", ") { "${name(it.tile)} ×${it.missing}" }
                add("Missing: $ingredients.")
            }
            if(need.outputSlotsNeeded>0) {
                val output=link.formula.outputTile
                if(output!=null) add("Make room for ${need.outputSlotsNeeded} more ${name(output)}.")
            }
            if(need.needsStartingLumen && inspected!=Tile.LUMEN)
                add("Find a Lumen to start Kindle Lumen.")
            need.stonePreparation?.let {
                val copies=if(it.craftsToCover==1) "1 batch" else "${it.craftsToCover} batches"
                add("Press Stone: $copies would use ${it.earthRequired} Earth. Ready now: ${it.currentlyPossible}.")
            }
        }
    }
}
