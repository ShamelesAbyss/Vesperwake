package com.shamelessabyss.vesperwake.core

enum class Moonwake(val gain:Float) {
    QUIET(0f), CLEAR_NIGHT(.26f), RAIN(.20f), FIRST_COLOR(.18f), UNDER_STONE(.13f), VITRIAL_HUSH(.18f);
    companion object {
        private fun clearNight(phase:Double)=phase>=.55 && phase<.93
        fun atColumn(phase:Double,weather:Weather,column:Int,sheltered:Boolean=false):Moonwake =
            from(phase,weather,sheltered,
                if(weather==Weather.CLEAR && clearNight(phase)) RegionClimate.at(column) else Biome.LANTERNFEN)

        fun from(phase:Double,weather:Weather,sheltered:Boolean=false,biome:Biome=Biome.LANTERNFEN):Moonwake = when {
            phase !in 0.0..<1.0 -> QUIET
            weather == Weather.RAIN -> if(sheltered) UNDER_STONE else RAIN
            phase < .14 -> FIRST_COLOR
            clearNight(phase) -> if(biome==Biome.VITRIAL_STEPPE) VITRIAL_HUSH else CLEAR_NIGHT
            else -> QUIET
        }
    }
}

/** Original four-second modal loops. Carriers and modulation are phase-periodic. */
object MoonwakeSynthesis {
    const val SECONDS=4
    const val FRAMES=Pcm22.RATE*SECONDS
    private val rainPartial=doubleArrayOf(224.0,288.0,384.0,496.0,544.0,672.0)
    private fun wave(hz:Double,t:Double)=StrictMath.sin(2.0*StrictMath.PI*hz*t)
    private fun mod(hz:Double,t:Double)=StrictMath.cos(2.0*StrictMath.PI*hz*t)
    internal fun signal(cue:Moonwake,t:Double):Double = when(cue) {
        Moonwake.QUIET -> 0.0
        Moonwake.UNDER_STONE -> (.61+.28*mod(.5,t))*
            (.033*wave(49.0,t)+.028*wave(73.5,t)+.014*wave(98.0,t))+
            (.44+.23*mod(.25,t))*.009*wave(147.0,t)
        // First Color: a low open fifth, with a faint upper answer in a slower phase.
        Moonwake.FIRST_COLOR -> (.63-.29*mod(.25,t))*
            (.036*wave(98.0,t)+.022*wave(147.0,t)+.018*wave(196.0,t)+.011*wave(294.0,t))+
            (.46-.38*mod(.5,t))*(.014*wave(261.75,t)+.008*wave(392.0,t))
        Moonwake.CLEAR_NIGHT -> (.72+.24*mod(.25,t))*(.064*wave(55.0,t)+.052*wave(82.5,t)+.023*wave(165.0,t))+.026*wave(220.25,t)
        // Vitrial Hush: lower glass partials with a faint, independently breathing upper voice.
        Moonwake.VITRIAL_HUSH -> (.65+.24*mod(.25,t)) *
            (.031*wave(73.25,t)+.030*wave(146.5,t)+.028*wave(219.75,t)) +
            (.52-.33*mod(.5,t))*(.017*wave(329.5,t)+.010*wave(439.5,t))
        Moonwake.RAIN -> {
            var sparkle=0.0
            for(f in rainPartial) sparkle+=wave(f+f/16,t)-wave(f-f/16,t)
            (.56+.38*mod(.5,t))*(.036*wave(73.5,t)+.030*wave(110.25,t)+.015*wave(220.5,t)+.004*sparkle)
        }
    }
    fun encode(cue:Moonwake):ByteArray {
        require(cue!=Moonwake.QUIET)
        return Pcm22.encode(FRAMES) { 32767*signal(cue,it.toDouble()/Pcm22.RATE) }
    }
}
