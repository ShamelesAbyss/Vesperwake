package com.shamelessabyss.vesperwake.core

/** Worker-owned: use completed fixed ticks to debounce roof edges and clear-night biome seams. */
class ShelterScoreStability {
    var admitted:Moonwake=Moonwake.QUIET; private set
    private var pending:Moonwake?=null
    private var last=-1L
    private var consecutive=0

    fun observe(tick:Long,proposed:Moonwake):Moonwake {
        require(tick>=0L)
        // Observe the same tick at most once. A new world must construct a new gate.
        if(tick==last) return admitted
        val nextTick=last>=0L && tick>last && tick-last==1L
        last=tick
        val rain=proposed==Moonwake.RAIN || proposed==Moonwake.UNDER_STONE
        val night=clearNight(proposed) && clearNight(admitted)
        if(!rain && !night) {
            admitted=proposed
            resetPending()
            return admitted
        }
        if(rain && admitted!=Moonwake.RAIN && admitted!=Moonwake.UNDER_STONE) admitted=Moonwake.RAIN
        if(proposed==admitted) {
            resetPending()
            return admitted
        }
        if(!nextTick || pending!=proposed) consecutive=0
        pending=proposed
        if(++consecutive>=STABLE_TICKS) {
            admitted=proposed
            resetPending()
        }
        return admitted
    }
    private fun clearNight(cue:Moonwake)=cue==Moonwake.CLEAR_NIGHT || cue==Moonwake.VITRIAL_HUSH
    private fun resetPending() { pending=null; consecutive=0 }
    companion object { const val STABLE_TICKS=24 }
}
