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

/** Offline original sixteen-second phrases; the old Moonwake beds above remain unchanged. */
object PrismaSynthesis {
    const val MUSIC_SECONDS = 16
    const val MUSIC_FRAMES = Pcm22.RATE * MUSIC_SECONDS
    const val AMBIENCE_SECONDS = 8
    const val AMBIENCE_FRAMES = Pcm22.RATE * AMBIENCE_SECONDS
    private val day = doubleArrayOf(261.63, 329.63, 392.00, 523.25, 440.00, 392.00, 329.63, 293.66,
        261.63, 392.00, 440.00, 329.63, 293.66, 329.63, 261.63, 196.00)
    private val night = doubleArrayOf(220.00, 0.0, 329.63, 293.66, 0.0, 261.63, 196.00, 0.0,
        220.00, 329.63, 0.0, 392.00, 293.66, 0.0, 261.63, 220.00)
    private val cave = doubleArrayOf(146.83, 0.0, 220.00, 0.0, 196.00, 164.81, 0.0, 130.81,
        146.83, 0.0, 261.63, 220.00, 0.0, 196.00, 164.81, 0.0)
    private val rain = doubleArrayOf(293.66, 349.23, 0.0, 440.00, 392.00, 0.0, 349.23, 261.63,
        293.66, 0.0, 440.00, 523.25, 0.0, 392.00, 349.23, 293.66)
    private val lanternfen = doubleArrayOf(261.63, 0.0, 329.63, 392.00, 440.00, 392.00, 329.63, 293.66,
        261.63, 329.63, 392.00, 440.00, 392.00, 329.63, 293.66, 261.63)
    private val vitrialSteppe = doubleArrayOf(293.66, 349.23, 440.00, 392.00, 349.23, 293.66, 261.63, 293.66,
        349.23, 392.00, 440.00, 523.25, 440.00, 392.00, 349.23, 293.66)
    private fun wave(hz: Double, t: Double) = StrictMath.sin(2.0 * StrictMath.PI * hz * t)
    private fun seam(t: Double, seconds: Int) = minOf(1.0, t / .04, (seconds - t) / .04).coerceAtLeast(0.0)

    internal fun musicSignal(theme: PrismaTheme, seconds: Double): Double = musicSignal(theme, seconds, null)

    internal fun musicSignal(theme: PrismaTheme, seconds: Double, biome: Biome?): Double {
        val t = ((seconds % MUSIC_SECONDS) + MUSIC_SECONDS) % MUSIC_SECONDS
        val beat = t.toInt()
        val age = t - beat
        val notes = when (theme) {
            PrismaTheme.SILENT -> return 0.0
            PrismaTheme.DAY -> when (biome) {
                Biome.LANTERNFEN -> lanternfen
                Biome.VITRIAL_STEPPE -> vitrialSteppe
                null -> day
            }
            PrismaTheme.NIGHT -> night
            PrismaTheme.CAVE -> cave
            PrismaTheme.RAIN -> rain
        }
        val hz = notes[beat]
        val note = if (hz == 0.0) 0.0 else minOf(1.0, age / .014) *
            StrictMath.exp(-4.5 * age) * (.065 * wave(hz, age) + .019 * wave(2 * hz, age))
        val bed = when (theme) {
            PrismaTheme.DAY -> when (biome) {
                Biome.LANTERNFEN -> .047 * wave(65.406, t) + .024 * wave(98.0, t) + .010 * wave(130.81, t)
                Biome.VITRIAL_STEPPE -> .047 * wave(73.416, t) + .024 * wave(110.0, t) + .010 * wave(146.83, t)
                null -> .047 * wave(65.406, t) + .024 * wave(98.0, t)
            }
            PrismaTheme.NIGHT -> .70 * MoonwakeSynthesis.signal(Moonwake.CLEAR_NIGHT, t % 4)
            PrismaTheme.CAVE -> .054 * wave(36.708, t) + .021 * wave(73.416, t) + .013 * wave(110.0, t)
            PrismaTheme.RAIN -> .75 * MoonwakeSynthesis.signal(Moonwake.RAIN, t % 4)
            PrismaTheme.SILENT -> 0.0
        }
        return seam(t, MUSIC_SECONDS) * (bed + note)
    }

    private fun grain(index: Int): Double {
        var n = index * 374761393 + 668265263
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0xffff) / 32767.5 - 1.0
    }

    private fun breeze(t: Double, hz: Int): Double {
        val position = t * hz
        val i = position.toInt()
        val mix = position - i
        val smooth = mix * mix * (3 - 2 * mix)
        return grain(i) * (1 - smooth) + grain(i + 1) * smooth
    }

    internal fun ambienceSignal(theme: PrismaAmbience, seconds: Double): Double {
        val t = ((seconds % AMBIENCE_SECONDS) + AMBIENCE_SECONDS) % AMBIENCE_SECONDS
        val signal = when (theme) {
            PrismaAmbience.SILENT -> 0.0
            PrismaAmbience.FIELD -> .11 * breeze(t, 38) + .017 * wave(137.0, t) * wave(.5, t)
            PrismaAmbience.NIGHT -> {
                val age = t % .5
                val chirp = if (age < .065) StrictMath.sin(StrictMath.PI * age / .065) else 0.0
                .06 * breeze(t, 22) + .024 * chirp * wave(1864.0, t)
            }
            PrismaAmbience.CAVE -> {
                val age = t % 2.0
                .025 * wave(42.0, t) + .026 * breeze(t, 14) +
                    .085 * minOf(1.0, age / .004) * StrictMath.exp(-12 * age) * wave(870.0, age)
            }
            PrismaAmbience.RAIN -> .095 * breeze(t, 1300) + .045 * breeze(t, 75) +
                .014 * wave(1613.0, t) * wave(7.0, t)
        }
        return seam(t, AMBIENCE_SECONDS) * signal
    }

    fun encode(theme: PrismaTheme): ByteArray {
        require(theme != PrismaTheme.SILENT)
        return centered(MUSIC_FRAMES, MUSIC_SECONDS) { musicSignal(theme, it) }
    }

    fun encode(theme: PrismaTheme, biome: Biome): ByteArray {
        require(theme == PrismaTheme.DAY)
        return centered(MUSIC_FRAMES, MUSIC_SECONDS) { musicSignal(theme, it, biome) }
    }

    fun encode(theme: PrismaAmbience): ByteArray {
        require(theme != PrismaAmbience.SILENT)
        return centered(AMBIENCE_FRAMES, AMBIENCE_SECONDS) { ambienceSignal(theme, it) }
    }

    /** Remove finite-loop DC with the same edge window, preserving a quiet join. */
    private fun centered(frames: Int, seconds: Int, signal: (Double) -> Double): ByteArray {
        var sum = 0.0
        var window = 0.0
        for (i in 0 until frames) {
            val t = i.toDouble() / Pcm22.RATE
            sum += signal(t)
            window += seam(t, seconds)
        }
        val dc = sum / window
        return Pcm22.encode(frames) { i ->
            val t = i.toDouble() / Pcm22.RATE
            32767 * (signal(t) - dc * seam(t, seconds))
        }
    }
}
