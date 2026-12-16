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

/** Read-only guidance; viewing it never exports or opens a document. */
object ExpeditionJournal {
    val saveCopy=JournalPage("Save a Copy",
        "Open Survey, then Manage, then Worlds. Choose Export save copy and create a new .vwse file.",
        "The copy holds the last committed save, not unsaved changes. Light Kept is a visit record and is not included. " +
        "To restore, choose Restore a copy in Worlds, pick your .vwse file, then confirm an empty slot.")
}
