package com.shamelessabyss.vesperwake.core

/** Draw-only crest extension for a confirmed strike. Never advances or predicts an encounter. */
object GlassbackTelegraph {
    fun warningVisible(sampledWarn:Boolean, warning:StrikeWarning?, enemyId:Long, tick:Long):Boolean =
        sampledWarn || remaining(warning,enemyId,tick)>0L

    private fun remaining(warning:StrikeWarning?,enemyId:Long,tick:Long):Long {
        if(warning==null || warning.enemyId!=enemyId || tick<0L || tick>=warning.release) return 0L
        return (warning.release-tick).takeIf { it<=GlassbackEncounter.TELL } ?: 0L
    }

    /** Zero preserves the existing static warning silhouette, including reduced-motion mode. */
    fun extension(warning: StrikeWarning?, enemyId: Long, tick: Long,
                  fraction: Double = 0.0, enabled: Boolean = true): Float {
        if(!enabled || !fraction.isFinite()) return 0f
        val remaining=remaining(warning,enemyId,tick)
        if(remaining==0L) return 0f
        val elapsed = (GlassbackEncounter.TELL - remaining).toDouble() + fraction.coerceIn(0.0, 1.0)
        val phase = (elapsed / GlassbackEncounter.TELL).coerceIn(0.0, 1.0)
        return (phase * phase * (3.0 - 2.0 * phase)).toFloat()
    }
}
