package com.shamelessabyss.vesperwake.core

/** Static player instructions, not an observed event or an earned milestone. */
object WorkshopJournal {
    val page:JournalPage=run {
        val press=Recipe.PRESS_STONE
        val kindle=Recipe.KINDLE_LUMEN
        val camp=FieldConstruction.TRAIL_CAMP
        val starter=kindle.cost(Tile.LUMEN)
        val net=kindle.units-starter
        JournalPage(
            "Keep a Spark",
            "Mine Earth and Moss. Press ${press.cost(Tile.EARTH)} Earth into ${press.units} Stone. " +
                "A trail camp uses ${camp.mossCost} Moss and ${camp.stoneCost} Stone. Look for two naturally open tiles with solid footing.",
            "Kindle needs ${kindle.cost(Tile.MOSS)} Moss, ${kindle.cost(Tile.STONE)} Stone and $starter carried Lumen. " +
                "It makes ${kindle.units} Lumen, a net gain of $net. Set one as a lamp, or keep one for another kindle."
        )
    }
}
