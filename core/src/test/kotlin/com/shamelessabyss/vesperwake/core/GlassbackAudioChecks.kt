package com.shamelessabyss.vesperwake.core

object GlassbackAudioChecks {
    fun run() {
        val creature = Sighting(7L, Species.GLASSBACK, 2, 8, Intent.WARN)
        val listenerX = 1.25
        val listenerY = 7.5
        val encounter = GlassbackEncounter()
        val animals = listOf(Sighting(2L, Species.MOSSKIPPER, 0, 8, Intent.WARN), creature)
        check(encounter.step(0, listenerX, listenerY, animals) == EncounterEvent.TELEGRAPH)
        val warning = checkNotNull(encounter.warning)
        check(warning.x == 1.5 && warning.y == 7.5) // Actual attack target, not source.
        val source = checkNotNull(GlassbackAudio.telegraph(warning, animals, listenerX, listenerY))
        check(source == GlassbackAudio.Offset(1.25, 0.0))
        check(source.dx != warning.x - listenerX)
        check(PositionalAudio.gains(source.dx, source.dy).right > PositionalAudio.gains(source.dx, source.dy).left)

        val leftCreature = creature.copy(x = 0)
        val leftEncounter = GlassbackEncounter()
        check(leftEncounter.step(0, listenerX, listenerY, listOf(leftCreature)) == EncounterEvent.TELEGRAPH)
        val left = checkNotNull(GlassbackAudio.telegraph(leftEncounter.warning, listOf(leftCreature), listenerX, listenerY))
        check(left.dx == -.75 && left.dy == 0.0)
        check(PositionalAudio.gains(left.dx, left.dy).left > PositionalAudio.gains(left.dx, left.dy).right)

        // Immutable offsets stay at the admitted position even if a later wildlife snapshot moves.
        val moved = creature.copy(x = 4, ground = 9)
        check(GlassbackAudio.telegraph(warning, listOf(moved), listenerX, listenerY) == GlassbackAudio.Offset(3.25, 1.0))
        check(source == GlassbackAudio.Offset(1.25, 0.0))
        check(GlassbackAudio.telegraph(warning.copy(x = 900.0, y = -900.0), animals, listenerX, listenerY) == source)
        check(GlassbackAudio.telegraph(null, animals, listenerX, listenerY) == null)
        check(GlassbackAudio.telegraph(warning.copy(enemyId = 99L), animals, listenerX, listenerY) == null)
        check(GlassbackAudio.telegraph(warning, emptyList(), listenerX, listenerY) == null)
        check(GlassbackAudio.telegraph(warning, listOf(creature.copy(species = Species.MOSSKIPPER)), listenerX, listenerY) == null)
        for (invalid in listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) {
            check(GlassbackAudio.telegraph(warning, animals, invalid, listenerY) == null)
            check(GlassbackAudio.telegraph(warning, animals, listenerX, invalid) == null)
        }
        println("Glassback audio: admitted real creature source, target distinction, sides, immutable offsets and missing-source silence passed")
    }
}
