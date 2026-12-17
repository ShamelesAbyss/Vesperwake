package com.shamelessabyss.vesperwake.core

data class BuildCommitLabel(val visual:String,val spoken:String)

/** Committed-action copy only. Readiness and aim changes must never produce a committed caption. */
object BuildCommitText {
    private fun materialName(tile:Tile)=when(tile) {
        Tile.EARTH->"Earth"
        Tile.MOSS->"Moss"
        Tile.STONE->"Stone"
        Tile.LUMEN->"Lumen"
        Tile.AIR,Tile.BEDROCK->null
    }
    private data class Copy(val accepted:BuildCommitLabel,val empty:BuildCommitLabel)
    private val materials=Array<Copy?>(Tile.entries.size){ ordinal ->
        materialName(Tile.entries[ordinal])?.let { name ->
            Copy(BuildCommitLabel("Placed $name","$name placed."),
                BuildCommitLabel("No $name carried","$name not placed. None in your Field Pack."))
        }
    }
    private val invalid=BuildCommitLabel("Material cannot be placed","That material cannot be placed.")
    private val noTarget=BuildCommitLabel("No build target","Nothing placed. No build target.")
    private val outOfReach=BuildCommitLabel("Too far to place","Nothing placed. That tile is out of reach.")
    private val occupied=BuildCommitLabel("That space is filled","Nothing placed. That tile is already occupied.")
    private val overlap=BuildCommitLabel("You're in that space","Nothing placed. You're standing in the target space.")
    private val terrainLimit=BuildCommitLabel("Terrain edit limit reached","Nothing placed. This world has reached its terrain edit limit.")
    private val changed=BuildCommitLabel("Placement didn't go through","Nothing placed. Try again if the target is still clear.")
    private val exhausted=BuildCommitLabel("Too exhausted to build","Nothing placed. You're too exhausted to build.")

    private val returnedOre=BuildCommitLabel("Restored natural Lumen","Lumen returned to its natural seam. No lamp installed.")

    /** Caller invokes only after actual `Sandbox.place` returned true. */
    fun accepted(material:Tile,lumen:LumenOrigin?=null):BuildCommitLabel?=
        if(material==Tile.LUMEN && lumen==LumenOrigin.NATURAL_ORE) returnedOre else materials[material.ordinal]?.accepted

    /** A null verdict means there was no ray-selected target. READY here is never success. */
    fun refused(material:Tile,status:PlacementStatus?):BuildCommitLabel {
        val copy=materials[material.ordinal] ?: return invalid
        return when(status) {
            null->noTarget
            PlacementStatus.READY->changed
            PlacementStatus.INVALID_MATERIAL->invalid
            PlacementStatus.OUT_OF_REACH->outOfReach
            PlacementStatus.NO_STOCK->copy.empty
            PlacementStatus.OCCUPIED->occupied
            PlacementStatus.BODY_OVERLAP->overlap
            PlacementStatus.EDIT_LIMIT->terrainLimit
        }
    }
    /** Only for the actual encounter gate, not a guessed state or stale callback. */
    fun exhausted(material:Tile):BuildCommitLabel=if(materials[material.ordinal]!=null) exhausted else invalid
}
