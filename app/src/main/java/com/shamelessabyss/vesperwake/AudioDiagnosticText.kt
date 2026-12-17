package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Moonwake

/** Describes local SoundPool/AudioManager state, not audibility or actual device output. */
internal object AudioDiagnosticText {
    fun describe(enabled:Boolean,effectsLoaded:Int,effectsTotal:Int,requested:Moonwake,
                 admitted:Moonwake?,pausedBySystem:Boolean):String {
        if(!enabled) return "Sound: Off"
        return "Sound: Enabled; effects loaded $effectsLoaded/$effectsTotal; " +
            "ambience requested: ${title(requested)}; SoundPool ambience stream: " +
            (admitted?.let { "${title(it)} admitted (audibility not checked)" } ?: "none") +
            if(pausedBySystem) "; Android audio focus paused" else ""
    }
    private fun title(cue:Moonwake)=when(cue) {
        Moonwake.QUIET -> "Quiet"
        Moonwake.CLEAR_NIGHT -> "Clear Night"
        Moonwake.RAIN -> "Rain"
        Moonwake.FIRST_COLOR -> "First Color"
        Moonwake.UNDER_STONE -> "Under Stone"
        Moonwake.VITRIAL_HUSH -> "Vitrial Hush"
    }
}
