package com.shamelessabyss.vesperwake.core

/** Integer percentages for native sliders. cues_enabled remains the master enable preference. */
data class AudioSettings(
    val enabled: Boolean = true,
    val master: Int = 80,
    val music: Int = 70,
    val ambience: Int = 60,
    val sfx: Int = 85,
) {
    fun sanitized(): AudioSettings = copy(master = master.coerceIn(0, 100),
        music = music.coerceIn(0, 100), ambience = ambience.coerceIn(0, 100), sfx = sfx.coerceIn(0, 100))

    fun effective(channel: AudioChannel): Float {
        if (!enabled) return 0f
        val value = when (channel) {
            AudioChannel.MASTER -> 100
            AudioChannel.MUSIC -> music
            AudioChannel.AMBIENCE -> ambience
            AudioChannel.SFX -> sfx
        }
        return master.coerceIn(0, 100) * value.coerceIn(0, 100) / 10_000f
    }

    fun withVolume(channel: AudioChannel, value: Int): AudioSettings = when (channel) {
        AudioChannel.MASTER -> copy(master = value.coerceIn(0, 100))
        AudioChannel.MUSIC -> copy(music = value.coerceIn(0, 100))
        AudioChannel.AMBIENCE -> copy(ambience = value.coerceIn(0, 100))
        AudioChannel.SFX -> copy(sfx = value.coerceIn(0, 100))
    }

    companion object {
        /** Null means a new installation; an explicitly saved false must stay false. */
        fun fromSaved(enabled: Boolean?, master: Int? = null, music: Int? = null,
            ambience: Int? = null, sfx: Int? = null): AudioSettings {
            val defaults = AudioSettings()
            return AudioSettings(enabled ?: defaults.enabled, master ?: defaults.master,
                music ?: defaults.music, ambience ?: defaults.ambience, sfx ?: defaults.sfx).sanitized()
        }
    }
}

enum class AudioChannel { MASTER, MUSIC, AMBIENCE, SFX }
enum class PrismaTheme(val gain: Float) { SILENT(0f), DAY(.48f), NIGHT(.40f), CAVE(.44f), RAIN(.42f) }
enum class PrismaAmbience(val gain: Float) { SILENT(0f), FIELD(.34f), NIGHT(.32f), CAVE(.36f), RAIN(.40f) }

data class AudioEnvironment(val music: PrismaTheme, val ambience: PrismaAmbience) {
    companion object {
        val SILENT = AudioEnvironment(PrismaTheme.SILENT, PrismaAmbience.SILENT)
        /** Weather currently has CLEAR and RAIN. Cave takes priority over outdoor weather. */
        fun from(phase: Double, weather: Weather, underground: Boolean = false): AudioEnvironment = when {
            !phase.isFinite() || phase !in 0.0..<1.0 -> SILENT
            underground -> AudioEnvironment(PrismaTheme.CAVE, PrismaAmbience.CAVE)
            weather == Weather.RAIN -> AudioEnvironment(PrismaTheme.RAIN, PrismaAmbience.RAIN)
            phase >= .55 && phase < .93 -> AudioEnvironment(PrismaTheme.NIGHT, PrismaAmbience.NIGHT)
            else -> AudioEnvironment(PrismaTheme.DAY, PrismaAmbience.FIELD)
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
