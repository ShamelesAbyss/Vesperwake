package com.shamelessabyss.vesperwake.core

/** Draw-only crest extension for a confirmed strike. Never advances or predicts an encounter. */
object GlassbackTelegraph {
    /** Zero preserves the existing static warning silhouette, including reduced-motion mode. */
    fun extension(warning: StrikeWarning?, enemyId: Long, tick: Long,
                  fraction: Double = 0.0, enabled: Boolean = true): Float {
        if (!enabled || warning == null || warning.enemyId != enemyId || tick < 0L ||
            tick >= warning.release || !fraction.isFinite()) return 0f
        // Both operands are nonnegative and release > tick, so this cannot overflow.
        val remaining = warning.release - tick
        if (remaining > GlassbackEncounter.TELL) return 0f
        val elapsed = (GlassbackEncounter.TELL - remaining).toDouble() + fraction.coerceIn(0.0, 1.0)
        val phase = (elapsed / GlassbackEncounter.TELL).coerceIn(0.0, 1.0)
        return (phase * phase * (3.0 - 2.0 * phase)).toFloat()
    }
}
