package com.shamelessabyss.vesperwake.core

object GlassbackTelegraphChecks {
    fun run() {
        val creature = Sighting(7L, Species.GLASSBACK, 2, 8, Intent.WARN)
        val encounter = GlassbackEncounter()
        check(encounter.step(0L, 1.25, 7.5, listOf(creature)) == EncounterEvent.TELEGRAPH)
        val warning = checkNotNull(encounter.warning)
        check(warning.release == GlassbackEncounter.TELL)
        check(GlassbackTelegraph.extension(warning, creature.id, 0L) == 0f)
        check(GlassbackTelegraph.extension(warning, creature.id, GlassbackEncounter.TELL / 2L) == .5f)
        val sampledGuard=creature.copy(intent=Intent.GUARD)
        val mid=warning.release/2L
        for(tick in 1L..mid) check(encounter.step(tick,1.25,7.5,listOf(sampledGuard))==EncounterEvent.NONE)
        check(encounter.warning==warning)
        check(GlassbackTelegraph.warningVisible(false,warning,creature.id,mid))
        check(GlassbackTelegraph.extension(warning,creature.id,mid)==.5f)
        check(GlassbackTelegraph.extension(warning,creature.id,mid,enabled=false)==0f)
        check(!GlassbackTelegraph.warningVisible(false,warning,creature.id,warning.release))
        check(!GlassbackTelegraph.warningVisible(false,warning,creature.id+1L,mid))
        check(GlassbackTelegraph.warningVisible(true,null,creature.id,mid))
        var previous = 0f
        for (tick in 0L until warning.release) {
            val extension = GlassbackTelegraph.extension(warning, creature.id, tick)
            check(extension.isFinite() && extension in previous..1f)
            check(extension == GlassbackTelegraph.extension(warning, creature.id, tick))
            val between = GlassbackTelegraph.extension(warning, creature.id, tick, .5)
            check(between >= extension && between <= 1f)
            check(GlassbackTelegraph.extension(warning, creature.id, tick, enabled = false) == 0f)
            previous = extension
        }
        check(previous > .99f)
        check(GlassbackTelegraph.extension(warning, creature.id, warning.release - 1L, 1.0) == 1f)
        check(GlassbackTelegraph.extension(warning, creature.id, warning.release) == 0f)
        check(GlassbackTelegraph.extension(warning, creature.id, warning.release + 1L) == 0f)
        check(GlassbackTelegraph.extension(warning, creature.id + 1L, 1L) == 0f)
        check(GlassbackTelegraph.extension(null, creature.id, 1L) == 0f)
        check(GlassbackTelegraph.extension(warning, creature.id, -1L) == 0f)
        check(GlassbackTelegraph.extension(warning.copy(release = warning.release + 1L), creature.id, 0L) == 0f)
        for (invalid in listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) {
            check(GlassbackTelegraph.extension(warning, creature.id, 1L, invalid) == 0f)
        }
        check(GlassbackTelegraph.extension(warning, creature.id, 1L, -9.0) == GlassbackTelegraph.extension(warning, creature.id, 1L))
        check(GlassbackTelegraph.extension(warning, creature.id, 1L, 9.0) == GlassbackTelegraph.extension(warning, creature.id, 1L, 1.0))
        for (release in listOf(Long.MIN_VALUE, -1L, 0L, Long.MAX_VALUE)) {
            check(GlassbackTelegraph.extension(warning.copy(release = release), creature.id, 0L) == 0f)
            check(GlassbackTelegraph.extension(warning.copy(release = release), creature.id, Long.MAX_VALUE) == 0f)
        }
        val farFuture = warning.copy(release = Long.MAX_VALUE)
        check(GlassbackTelegraph.extension(farFuture, creature.id, Long.MAX_VALUE - GlassbackEncounter.TELL) == 0f)
        val nearEnd = GlassbackTelegraph.extension(farFuture, creature.id, Long.MAX_VALUE - 1L)
        check(nearEnd.isFinite() && nearEnd > .99f && nearEnd <= 1f)
        check(encounter.warning == warning && encounter.resolve == 3) // Pure presentation, no mutation.
        println("GLASSBACK_TELEGRAPH_PASS actual warning, monotonic tick envelope, immutable encounter, reduced-motion/static fallback and extreme ticks")
    }
}
