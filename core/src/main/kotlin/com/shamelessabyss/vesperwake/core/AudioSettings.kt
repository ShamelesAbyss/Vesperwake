package com.shamelessabyss.vesperwake.core

/** Integer percentages for native sliders. cues_enabled remains the master enable preference. */
data class AudioSettings(
    val enabled: Boolean = true,
    val master: Int = 80,
    val music: Int = 70,
    val ambience: Int = 60,
    val sfx: Int = 85,
    val cinematic: Int = 100,
    val creatures: Int = sfx,
) {
    fun sanitized(): AudioSettings = copy(master = master.coerceIn(0, 100),
        music = music.coerceIn(0, 100), ambience = ambience.coerceIn(0, 100), sfx = sfx.coerceIn(0, 100), cinematic = cinematic.coerceIn(0, 100), creatures = creatures.coerceIn(0,100))

    fun effective(channel: AudioChannel): Float {
        if (!enabled) return 0f
        val value = when (channel) {
            AudioChannel.MASTER -> 100
            AudioChannel.MUSIC -> music
            AudioChannel.AMBIENCE -> ambience
            AudioChannel.SFX -> sfx
            AudioChannel.CINEMATIC -> cinematic
            AudioChannel.CREATURES -> creatures
        }
        return master.coerceIn(0, 100) * value.coerceIn(0, 100) / 10_000f
    }

    fun withVolume(channel: AudioChannel, value: Int): AudioSettings = when (channel) {
        AudioChannel.MASTER -> copy(master = value.coerceIn(0, 100))
        AudioChannel.MUSIC -> copy(music = value.coerceIn(0, 100))
        AudioChannel.AMBIENCE -> copy(ambience = value.coerceIn(0, 100))
        AudioChannel.SFX -> copy(sfx = value.coerceIn(0, 100))
        AudioChannel.CINEMATIC -> copy(cinematic = value.coerceIn(0, 100))
        AudioChannel.CREATURES -> copy(creatures = value.coerceIn(0,100))
    }

    companion object {
        /** Null means a new installation; an explicitly saved false must stay false. */
        fun fromSaved(enabled: Boolean?, master: Int? = null, music: Int? = null,
            ambience: Int? = null, sfx: Int? = null, cinematic: Int? = null, creatures: Int? = null): AudioSettings {
            val defaults = AudioSettings()
            return AudioSettings(enabled ?: defaults.enabled, master ?: defaults.master,
                music ?: defaults.music, ambience ?: defaults.ambience, sfx ?: defaults.sfx, cinematic ?: defaults.cinematic, creatures ?: sfx ?: defaults.sfx).sanitized()
        }
    }
}

enum class AudioChannel { MASTER, MUSIC, AMBIENCE, SFX, CINEMATIC, CREATURES }
enum class PrismaTheme(val gain: Float) { SILENT(0f), DAY(.48f), NIGHT(.40f), CAVE(.44f), RAIN(.42f) }
enum class PrismaAmbience(val gain: Float) { SILENT(0f), FIELD(.34f), NIGHT(.32f), CAVE(.36f), RAIN(.40f) }

/** A single music-channel target, shared by core selection and the native streaming owner. */
sealed interface AudioMusic {
    val key: String
    val gain: Float
    fun encode(): ByteArray

    data class Prisma(val theme: PrismaTheme) : AudioMusic {
        init { require(theme != PrismaTheme.SILENT) }
        override val key = "music-${theme.name}"
        override val gain = theme.gain
        override fun encode() = PrismaSynthesis.encode(theme)
    }

    /** Biome-specific daytime score; night, rain, cave, and admitted Moonwake cues keep priority. */
    data class BiomePrisma(val theme: PrismaTheme, val biome: Biome) : AudioMusic {
        init { require(theme == PrismaTheme.DAY) }
        override val key = "music-${theme.name}-${biome.name}"
        override val gain = theme.gain
        override fun encode() = PrismaSynthesis.encode(theme, biome)
    }

    data class MoonwakeScore(val cue: Moonwake) : AudioMusic {
        init { require(cue != Moonwake.QUIET) }
        override val key = "moonwake-${cue.name}"
        override val gain = cue.gain
        override fun encode() = MoonwakeSynthesis.encode(cue)
    }
}

data class AudioEnvironment(val music: PrismaTheme, val ambience: PrismaAmbience,
    val moonwake: Moonwake? = null, val biome: Biome? = null) {
    /** Special Genesis phrases replace, never stack with, the PRISMA music voice. */
    val musicStream: AudioMusic? = when {
        moonwake == Moonwake.QUIET -> null
        moonwake != null -> AudioMusic.MoonwakeScore(moonwake)
        music == PrismaTheme.DAY && biome != null -> AudioMusic.BiomePrisma(music, biome)
        music != PrismaTheme.SILENT -> AudioMusic.Prisma(music)
        else -> null
    }

    companion object {
        val SILENT = AudioEnvironment(PrismaTheme.SILENT, PrismaAmbience.SILENT)
        /**
         * Without an admission, retain the raw PRISMA context API (including cave priority).
         * With one, rain/roof and clear-night biome transitions belong to the worker's gate:
         * never re-derive them from instantaneous depth, weather, or biome on the audio thread.
         * PRISMA night/rain already contain their Moonwake beds; the other phrases stream intact.
         * Admitted CLEAR_NIGHT keeps its NIGHT music bed; only ambience follows raw depth.
         */
        fun from(phase: Double, weather: Weather, underground: Boolean = false,
            admittedCue: Moonwake? = null, biome: Biome? = null): AudioEnvironment {
            if (!phase.isFinite() || phase !in 0.0..<1.0) return SILENT
            val cave = AudioEnvironment(PrismaTheme.CAVE, PrismaAmbience.CAVE)
            val day = AudioEnvironment(PrismaTheme.DAY, PrismaAmbience.FIELD, biome = biome)
            return when (admittedCue) {
                Moonwake.RAIN -> AudioEnvironment(PrismaTheme.RAIN, PrismaAmbience.RAIN)
                Moonwake.UNDER_STONE -> AudioEnvironment(PrismaTheme.SILENT, PrismaAmbience.CAVE, admittedCue)
                Moonwake.FIRST_COLOR -> AudioEnvironment(PrismaTheme.SILENT,
                    if (underground) PrismaAmbience.CAVE else PrismaAmbience.FIELD, admittedCue)
                Moonwake.VITRIAL_HUSH -> AudioEnvironment(PrismaTheme.SILENT, PrismaAmbience.NIGHT, admittedCue)
                Moonwake.CLEAR_NIGHT -> AudioEnvironment(PrismaTheme.NIGHT,
                    if (underground) PrismaAmbience.CAVE else PrismaAmbience.NIGHT)
                Moonwake.QUIET -> if (underground) cave else day
                null -> when {
                    underground -> cave
                    weather == Weather.RAIN -> AudioEnvironment(PrismaTheme.RAIN, PrismaAmbience.RAIN)
                    phase >= .55 && phase < .93 -> AudioEnvironment(PrismaTheme.NIGHT, PrismaAmbience.NIGHT)
                    else -> day
                }
            }
        }
    }
}

/** Fire on confirmed actions/state edges, not once per render frame. */
enum class AudioEvent(val cue: GlassCue) {
    FOOTSTEP(GlassCue.STEP), JUMP(GlassCue.JUMP), LAND(GlassCue.LAND),
    CRAFT(GlassCue.CRAFT), UI_CONFIRM(GlassCue.UI), UI_BACK(GlassCue.UI_BACK),
    CREATURE(GlassCue.CREATURE), ATTACK(GlassCue.ATTACK), HURT(GlassCue.HIT),
    GUARD(GlassCue.GUARD), DEFEAT(GlassCue.DEFEAT), PLACE(GlassCue.PLACE),
}

/** Android-free authority gates. Transient loss never triggers another focus request. */
class AudioPolicy {
    var foreground: Boolean = false; private set
    var focus: AudioFocusState = AudioFocusState.NONE; private set
    var routeBlocked: Boolean = false; private set
    val canRequestFocus: Boolean
        get() = foreground && !routeBlocked && focus == AudioFocusState.NONE
    val canPlay: Boolean
        get() = foreground && !routeBlocked && (focus == AudioFocusState.GAIN || focus == AudioFocusState.DUCK)
    val routeGain: Float get() = if (focus == AudioFocusState.DUCK) .25f else 1f

    /** Lifecycle resume is not user consent to use a changed audio output. */
    fun resume() { foreground = true; focus = AudioFocusState.NONE }
    fun pause() { foreground = false; focus = AudioFocusState.NONE }
    fun focusChanged(value: AudioFocusState) { focus = value }
    /** Releasing focus must preserve any noisy-route latch. */
    fun abandon() { focus = AudioFocusState.NONE }
    fun noisyRoute() { routeBlocked = true; focus = AudioFocusState.NONE }
    /** Only the explicit foreground Resume audio output action may acknowledge the route. */
    fun acknowledgeRoute() { if (foreground) { routeBlocked = false; focus = AudioFocusState.NONE } }

    companion object {
        /** Constant-rate ramp; no overshoot, independent of frame count. */
        fun ramp(current: Float, target: Float, elapsedMillis: Long, durationMillis: Long = 800): Float {
            val from = if (current.isFinite()) current.coerceIn(0f, 1f) else 0f
            val to = if (target.isFinite()) target.coerceIn(0f, 1f) else 0f
            if (durationMillis <= 0) return to
            val step = elapsedMillis.coerceAtLeast(0).toFloat() / durationMillis
            return when {
                from < to -> minOf(to, from + step)
                from > to -> maxOf(to, from - step)
                else -> to
            }
        }
    }
}

enum class AudioFocusState { NONE, GAIN, DUCK, TRANSIENT_LOSS, PERMANENT_LOSS }
