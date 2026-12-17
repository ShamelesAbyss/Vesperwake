package com.shamelessabyss.vesperwake.core

/** Presentation-only source selection. Call on WorldLane immediately after TELEGRAPH admission. */
object GlassbackAudio {
    data class Offset(val dx: Double, val dy: Double)

    /** StrikeWarning.x/y locate the target cell; sound originates at its matching real creature. */
    fun telegraph(warning: StrikeWarning?, animals: List<Sighting>, listenerX: Double, listenerY: Double): Offset? {
        if (warning == null || !listenerX.isFinite() || !listenerY.isFinite()) return null
        val source = animals.firstOrNull { it.id == warning.enemyId && it.species == Species.GLASSBACK }
            ?: return null
        val dx = source.x + .5 - listenerX
        val dy = source.ground - .5 - listenerY
        return if (dx.isFinite() && dy.isFinite()) Offset(dx, dy) else null
    }
}
