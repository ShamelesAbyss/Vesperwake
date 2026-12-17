package com.shamelessabyss.vesperwake.core

/** Presentation-only query: call on the world lane after physics, never from a posted callback. */
object FootstepAudio {
    fun cue(world:Sandbox):GlassCue? {
        if(!world.isGrounded) return null
        val cell=world.groundedCell()
        // Multi-column/otherwise unconfirmed contact must not guess a surface or reveal ore.
        if(cell==Long.MIN_VALUE) return GlassCue.STEP
        return materialCue(world.tile((cell shr 32).toInt(),cell.toInt()))
    }

    /** AIR is an inconsistent support observation; retain the neutral legacy tread. */
    internal fun materialCue(tile:Tile):GlassCue = when(tile) {
        Tile.MOSS -> GlassCue.STEP_MOSS
        Tile.EARTH -> GlassCue.STEP_EARTH
        Tile.STONE,Tile.LUMEN,Tile.BEDROCK -> GlassCue.STEP_STONE
        Tile.AIR -> GlassCue.STEP
    }

    /** Same timestamp and 110 ms interval for all treads; playback still uses the actual cue. */
    fun throttleCue(cue:GlassCue):GlassCue = when(cue) {
        GlassCue.STEP_MOSS,GlassCue.STEP_EARTH,GlassCue.STEP_STONE -> GlassCue.STEP
        else -> cue
    }
}
