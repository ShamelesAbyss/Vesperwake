package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs

/** Parent can call PrismaAudioChecks.run() from its check entry point; no Android needed. */
object PrismaAudioChecks {
    fun run() {
        settings()
        policy()
        noisyRouteLifecycle()
        environment()
        admittedScores()
        clearNightDepth()
        stabilizedScores()
        synthesis()
        println("Prisma audio: settings migration, channel isolation, focus/route lifecycle latch, admitted Genesis stream selection, bounded original PCM OK")
    }

    private fun settings() {
        val fresh = AudioSettings.fromSaved(null)
        check(fresh.enabled)
        check(AudioSettings.fromSaved(true,sfx=0).creatures==0)
        val separate=AudioSettings.fromSaved(true,sfx=60,creatures=0)
        check(separate.effective(AudioChannel.CREATURES)==0f && separate.sfx==60)
        val film=AudioSettings.fromSaved(true,master=50,music=0,cinematic=60)
        check(film.effective(AudioChannel.CINEMATIC)==.3f && film.effective(AudioChannel.MUSIC)==0f)
        check(film.withVolume(AudioChannel.CINEMATIC,-1).cinematic==0)
        check(film.withVolume(AudioChannel.CINEMATIC,101).cinematic==100)
        check(!AudioSettings.fromSaved(false).enabled)
        check(AudioSettings.fromSaved(true, -1, 101, Int.MIN_VALUE, Int.MAX_VALUE) ==
            AudioSettings(true, 0, 100, 0, 100))
        val full = AudioSettings(true, 100, 100, 100, 100)
        for (channel in AudioChannel.entries) check(full.effective(channel) == 1f)
        val musicOff = full.withVolume(AudioChannel.MUSIC, 0)
        check(musicOff.effective(AudioChannel.MUSIC) == 0f)
        check(musicOff.effective(AudioChannel.AMBIENCE) == 1f && musicOff.effective(AudioChannel.SFX) == 1f)
        check(full.copy(master = 50, music = 50).effective(AudioChannel.MUSIC) == .25f)
        for (channel in AudioChannel.entries) {
            check(full.copy(enabled = false).effective(channel) == 0f)
            check(full.copy(master = 0).effective(channel) == 0f)
        }
    }

    private fun policy() {
        val p = AudioPolicy()
        check(!p.canPlay && !p.canRequestFocus)
        p.resume(); check(p.canRequestFocus && !p.canPlay)
        p.focusChanged(AudioFocusState.GAIN); check(p.canPlay && !p.canRequestFocus)
        p.focusChanged(AudioFocusState.DUCK); check(p.canPlay && p.routeGain == .25f)
        p.focusChanged(AudioFocusState.TRANSIENT_LOSS); check(!p.canPlay && !p.canRequestFocus)
        p.focusChanged(AudioFocusState.GAIN); check(p.canPlay && p.routeGain == 1f)
        p.noisyRoute(); check(!p.canPlay && !p.canRequestFocus)
        p.focusChanged(AudioFocusState.GAIN); check(!p.canPlay) // A focus gain cannot undo unplug safety.
        p.acknowledgeRoute(); check(p.canRequestFocus)
        p.focusChanged(AudioFocusState.PERMANENT_LOSS); check(!p.canPlay && !p.canRequestFocus)
        p.pause(); p.focusChanged(AudioFocusState.GAIN); check(!p.canPlay)
        p.resume(); check(p.canRequestFocus)
        p.pause(); p.acknowledgeRoute(); check(!p.canRequestFocus)
        check(AudioPolicy.ramp(0f, 1f, 400) == .5f)
        check(AudioPolicy.ramp(.5f, 0f, 800) == 0f)
        check(AudioPolicy.ramp(1f, 0f, 400) == .5f)
        check(AudioPolicy.ramp(.2f, .8f, 0) == .2f)
        check(AudioPolicy.ramp(0f, 1f, 800) == 1f)
        check(AudioPolicy.ramp(Float.NaN, Float.NaN, 80) == 0f)
        var rise = 0f; var fall = 1f
        repeat(20) {
            rise = AudioPolicy.ramp(rise, 1f, 40)
            fall = AudioPolicy.ramp(fall, 0f, 40)
            check(rise in 0f..1f && fall in 0f..1f)
            check(abs(rise + fall - 1f) < .00001f)
        }
        check(rise == 1f && fall == 0f)
    }

    private fun noisyRouteLifecycle() {
        // Both Android event orderings must retain consent requirements across Activity resume.
        for (disconnectWhilePaused in listOf(false, true)) {
            val p = AudioPolicy()
            p.resume()
            p.focusChanged(AudioFocusState.GAIN)
            check(p.canPlay)
            if (disconnectWhilePaused) p.pause()
            p.noisyRoute()
            check(p.routeBlocked && !p.canPlay && !p.canRequestFocus)
            if (!disconnectWhilePaused) p.pause()
            check(!p.foreground && p.routeBlocked)
            p.abandon()
            check(p.routeBlocked && !p.canPlay && !p.canRequestFocus)
            p.acknowledgeRoute() // Background actions cannot acknowledge output consent.
            check(p.routeBlocked)
            p.focusChanged(AudioFocusState.GAIN) // Stale focus callbacks cannot play while paused.
            check(!p.canPlay && !p.canRequestFocus && p.routeBlocked)
            p.resume()
            check(p.foreground && p.routeBlocked && !p.canPlay && !p.canRequestFocus)
            p.focusChanged(AudioFocusState.GAIN)
            check(p.routeBlocked && !p.canPlay && !p.canRequestFocus)
            p.abandon()
            p.pause()
            p.resume() // Repeated lifecycle transitions still cannot acknowledge the route.
            check(p.routeBlocked && !p.canPlay && !p.canRequestFocus)
            p.acknowledgeRoute() // Explicit foreground Resume audio output action.
            check(!p.routeBlocked && p.canRequestFocus && !p.canPlay)
            p.focusChanged(AudioFocusState.GAIN)
            check(p.canPlay)
            p.pause()
            check(!p.canPlay && !p.canRequestFocus)
        }
    }

    private fun environment() {
        check(AudioEnvironment.from(.3, Weather.CLEAR).music == PrismaTheme.DAY)
        check(AudioEnvironment.from(.55, Weather.CLEAR).music == PrismaTheme.NIGHT)
        check(AudioEnvironment.from(.93, Weather.CLEAR).music == PrismaTheme.DAY)
        check(AudioEnvironment.from(.8, Weather.RAIN).music == PrismaTheme.RAIN)
        check(AudioEnvironment.from(.8, Weather.RAIN, true).music == PrismaTheme.CAVE)
        val fen = AudioEnvironment.from(.3, Weather.CLEAR, biome = Biome.LANTERNFEN)
        val steppe = AudioEnvironment.from(.3, Weather.CLEAR, biome = Biome.VITRIAL_STEPPE)
        check(fen.musicStream == AudioMusic.BiomePrisma(PrismaTheme.DAY, Biome.LANTERNFEN))
        check(steppe.musicStream == AudioMusic.BiomePrisma(PrismaTheme.DAY, Biome.VITRIAL_STEPPE))
        check(fen.musicStream?.key != steppe.musicStream?.key)
        check(AudioEnvironment.from(.8, Weather.CLEAR, biome = Biome.LANTERNFEN).musicStream ==
            AudioMusic.Prisma(PrismaTheme.NIGHT))
        check(AudioEnvironment.from(.3, Weather.RAIN, biome = Biome.VITRIAL_STEPPE).musicStream ==
            AudioMusic.Prisma(PrismaTheme.RAIN))
        check(AudioEnvironment.from(.3, Weather.CLEAR, underground = true,
            biome = Biome.VITRIAL_STEPPE).musicStream == AudioMusic.Prisma(PrismaTheme.CAVE))
        check(AudioEnvironment.from(.3, Weather.CLEAR, admittedCue = Moonwake.CLEAR_NIGHT,
            biome = Biome.VITRIAL_STEPPE).musicStream == AudioMusic.Prisma(PrismaTheme.NIGHT))
        for (phase in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 1.0))
            check(AudioEnvironment.from(phase, Weather.RAIN, true) == AudioEnvironment.SILENT)
        check(GlassCue.entries.take(5).map { it.name } == listOf("STONE", "LUMEN", "PLACE", "ECHO", "ARCH"))
        check(AudioEvent.FOOTSTEP.cue == GlassCue.STEP && AudioEvent.HURT.cue == GlassCue.HIT)
    }

    private fun admittedScores() {
        // Dawn and noon share the raw PRISMA DAY mood; the admitted cue must still change playback.
        val dawn = AudioEnvironment.from(.08, Weather.CLEAR, admittedCue = Moonwake.FIRST_COLOR)
        val noon = AudioEnvironment.from(.3, Weather.CLEAR, admittedCue = Moonwake.QUIET)
        check(AudioEnvironment.from(.08, Weather.CLEAR) == AudioEnvironment.from(.3, Weather.CLEAR))
        check(dawn != noon && dawn.musicStream == AudioMusic.MoonwakeScore(Moonwake.FIRST_COLOR))
        check(noon.musicStream == AudioMusic.Prisma(PrismaTheme.DAY))
        check(noon.ambience == PrismaAmbience.FIELD)

        // These are the exact key/gain/encoder targets consumed by GlassSound.sync(), not labels.
        for (cue in listOf(Moonwake.FIRST_COLOR, Moonwake.UNDER_STONE, Moonwake.VITRIAL_HUSH)) {
            val environment = AudioEnvironment.from(.08, Weather.RAIN, underground = true, admittedCue = cue)
            val stream = checkNotNull(environment.musicStream)
            check(stream == AudioMusic.MoonwakeScore(cue))
            check(stream.key == "moonwake-${cue.name}" && stream.gain == cue.gain)
            check(stream.encode().contentEquals(MoonwakeSynthesis.encode(cue)))
            check(stream.encode().size == 44 + MoonwakeSynthesis.FRAMES * 2)
        }
        check(dawn.ambience == PrismaAmbience.FIELD)
        val undergroundDawn = AudioEnvironment.from(.08, Weather.CLEAR, underground = true,
            admittedCue = Moonwake.FIRST_COLOR)
        check(undergroundDawn.musicStream == dawn.musicStream && undergroundDawn.ambience == PrismaAmbience.CAVE)
        val sheltered = AudioEnvironment.from(.8, Weather.RAIN, admittedCue = Moonwake.UNDER_STONE)
        check(sheltered.ambience == PrismaAmbience.CAVE)
        check(sheltered.music != PrismaTheme.RAIN)
        val vitrial = AudioEnvironment.from(.8, Weather.CLEAR, admittedCue = Moonwake.VITRIAL_HUSH)
        check(vitrial.ambience == PrismaAmbience.NIGHT && vitrial != AudioEnvironment.from(.8, Weather.CLEAR))

        // Retain the longer PRISMA scores where their Moonwake beds already match the admission.
        val rain = AudioEnvironment.from(.3, Weather.CLEAR, underground = true, admittedCue = Moonwake.RAIN)
        check(rain.musicStream == AudioMusic.Prisma(PrismaTheme.RAIN) && rain.ambience == PrismaAmbience.RAIN)
        val night = AudioEnvironment.from(.3, Weather.CLEAR, admittedCue = Moonwake.CLEAR_NIGHT)
        check(night.musicStream == AudioMusic.Prisma(PrismaTheme.NIGHT) && night.ambience == PrismaAmbience.NIGHT)
        val cave = AudioEnvironment.from(.3, Weather.CLEAR, underground = true, admittedCue = Moonwake.QUIET)
        check(cave.musicStream == AudioMusic.Prisma(PrismaTheme.CAVE) && cave.ambience == PrismaAmbience.CAVE)
        check(AudioEnvironment.SILENT.musicStream == null)
        for (phase in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 1.0)) {
            for (cue in Moonwake.entries)
                check(AudioEnvironment.from(phase, Weather.RAIN, true, cue) == AudioEnvironment.SILENT)
        }
        check(runCatching { AudioMusic.Prisma(PrismaTheme.SILENT) }.isFailure)
        check(runCatching { AudioMusic.MoonwakeScore(Moonwake.QUIET) }.isFailure)
    }

    private fun clearNightDepth() {
        val expected = AudioMusic.Prisma(PrismaTheme.NIGHT)
        val expectedPcm = expected.encode()
        for (phase in listOf(.08, .3, .8, .95)) {
            for (weather in Weather.entries) {
                val surface = AudioEnvironment.from(phase, weather, admittedCue = Moonwake.CLEAR_NIGHT)
                val underground = AudioEnvironment.from(phase, weather, underground = true,
                    admittedCue = Moonwake.CLEAR_NIGHT)
                // Depth can change ambience, never replace the admitted CLEAR_NIGHT music bed.
                check(surface.music == PrismaTheme.NIGHT && underground.music == PrismaTheme.NIGHT)
                check(surface.musicStream == underground.musicStream && surface.musicStream == expected)
                check(surface.ambience == PrismaAmbience.NIGHT)
                check(underground.ambience == PrismaAmbience.CAVE && underground.ambience != surface.ambience)
                val stream = checkNotNull(underground.musicStream)
                check(stream.key == "music-NIGHT" && stream.gain == PrismaTheme.NIGHT.gain)
                check(stream.encode().contentEquals(expectedPcm))
            }
        }
        // The raw, unadmitted context API still gives caves priority on both channels.
        val raw = AudioEnvironment.from(.8, Weather.CLEAR, underground = true)
        check(raw.musicStream == AudioMusic.Prisma(PrismaTheme.CAVE) && raw.ambience == PrismaAmbience.CAVE)
        println("ADMITTED_CLEAR_NIGHT_DEPTH_PASS same NIGHT key/gain/PCM, NIGHT/CAVE ambience, raw cave priority intact")
    }

    private fun stabilizedScores() {
        val gate = ShelterScoreStability()
        fun observed(tick: Long, proposed: Moonwake): AudioEnvironment {
            val admitted = gate.observe(tick, proposed)
            // Raw depth flicker cannot bypass either direction of the roof admission gate.
            return AudioEnvironment.from(.8, Weather.RAIN, tick % 2L == 0L, admitted)
        }
        val rain = AudioMusic.Prisma(PrismaTheme.RAIN)
        val roof = AudioMusic.MoonwakeScore(Moonwake.UNDER_STONE)
        check(observed(0, Moonwake.RAIN).musicStream == rain)
        for (tick in 1L until ShelterScoreStability.STABLE_TICKS.toLong()) {
            check(observed(tick, Moonwake.UNDER_STONE).musicStream == rain)
            check(observed(tick, Moonwake.UNDER_STONE).musicStream == rain) // Duplicate frame, not a tick.
        }
        val covered = observed(24, Moonwake.UNDER_STONE)
        check(covered.musicStream == roof && covered.ambience == PrismaAmbience.CAVE)
        for (tick in 25L..47L) check(observed(tick, Moonwake.RAIN) == covered)
        check(observed(48, Moonwake.RAIN).musicStream == rain)
        // Clear-night biome admissions must also survive raw biome/context changes.
        check(observed(49, Moonwake.CLEAR_NIGHT).musicStream == AudioMusic.Prisma(PrismaTheme.NIGHT))
        for (tick in 50L..72L) {
            val admitted = gate.observe(tick, Moonwake.VITRIAL_HUSH)
            val underground = tick % 2L == 0L
            val environment = AudioEnvironment.from(.8, Weather.CLEAR, underground, admitted)
            check(environment.musicStream == AudioMusic.Prisma(PrismaTheme.NIGHT))
            check(environment.ambience == if (underground) PrismaAmbience.CAVE else PrismaAmbience.NIGHT)
        }
        val admitted = gate.observe(73, Moonwake.VITRIAL_HUSH)
        check(AudioEnvironment.from(.8, Weather.CLEAR, admittedCue = admitted).musicStream ==
            AudioMusic.MoonwakeScore(Moonwake.VITRIAL_HUSH))
        check(observed(74, Moonwake.FIRST_COLOR).musicStream == AudioMusic.MoonwakeScore(Moonwake.FIRST_COLOR))
        check(observed(75, Moonwake.QUIET).musicStream == AudioMusic.Prisma(PrismaTheme.DAY))
        println("ADMITTED_AUDIO_STREAM_PASS dawn, exact 24-tick roof/open and night biome admissions reach key/gain/PCM target")
    }

    private fun synthesis() {
        val hashes = HashSet<String>()
        for (theme in PrismaTheme.entries.filter { it != PrismaTheme.SILENT }) {
            val wav = PrismaSynthesis.encode(theme)
            check(wav.contentEquals(PrismaSynthesis.encode(theme)))
            val stream = AudioMusic.Prisma(theme)
            check(stream.key == "music-${theme.name}" && stream.gain == theme.gain)
            check(wav.contentEquals(stream.encode()))
            checkWave(wav, PrismaSynthesis.MUSIC_FRAMES)
            check(hashes.add(hash(wav)))
            check(abs(PrismaSynthesis.musicSignal(theme, 0.0) - PrismaSynthesis.musicSignal(theme, 16.0)) < 1e-12)
        }
        for (theme in PrismaAmbience.entries.filter { it != PrismaAmbience.SILENT }) {
            val wav = PrismaSynthesis.encode(theme)
            check(wav.contentEquals(PrismaSynthesis.encode(theme)))
            checkWave(wav, PrismaSynthesis.AMBIENCE_FRAMES)
            check(hashes.add(hash(wav)))
            check(abs(PrismaSynthesis.ambienceSignal(theme, 0.0) - PrismaSynthesis.ambienceSignal(theme, 8.0)) < 1e-12)
        }
        val biomePcm = Biome.entries.map { biome ->
            val wav = PrismaSynthesis.encode(PrismaTheme.DAY, biome)
            val stream = AudioMusic.BiomePrisma(PrismaTheme.DAY, biome)
            check(wav.contentEquals(stream.encode()))
            check(stream.key == "music-DAY-${biome.name}" && stream.gain == PrismaTheme.DAY.gain)
            checkWave(wav, PrismaSynthesis.MUSIC_FRAMES)
            check(wav.contentEquals(PrismaSynthesis.encode(PrismaTheme.DAY, biome)))
            check(hashes.add(hash(wav)))
            check(abs(PrismaSynthesis.musicSignal(PrismaTheme.DAY, 0.0, biome) -
                PrismaSynthesis.musicSignal(PrismaTheme.DAY, 16.0, biome)) < 1e-12)
            hash(wav)
        }
        check(biomePcm.distinct().size == Biome.entries.size)
        check(runCatching { PrismaSynthesis.encode(PrismaTheme.NIGHT, Biome.LANTERNFEN) }.isFailure)
        check(runCatching { PrismaSynthesis.encode(PrismaTheme.SILENT) }.isFailure)
        check(runCatching { PrismaSynthesis.encode(PrismaAmbience.SILENT) }.isFailure)
        // Legacy tests include ARCH's pinned SHA-256, all cue bounds, and Moonwake's original lengths/gains.
        checkAudio()
        checkMoonwake()
    }

    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun checkWave(wav: ByteArray, frames: Int) {
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        check(wav.size == 44 + frames * 2 && b.getInt(40) == frames * 2)
        check(wav.copyOfRange(0, 4).decodeToString() == "RIFF")
        check(wav.copyOfRange(8, 12).decodeToString() == "WAVE")
        check(b.getInt(24) == 22_050 && b.getShort(20).toInt() == 1 && b.getShort(34).toInt() == 16)
        var peak = 0
        var dc = 0L
        for (offset in 44 until wav.size step 2) {
            val sample = b.getShort(offset).toInt()
            peak = maxOf(peak, abs(sample)); dc += sample
        }
        check(peak in 400..12_000) { "PCM peak $peak" }
        check(abs(dc.toDouble() / frames) < 40) { "DC bias $dc / $frames" }
        check(abs(b.getShort(44).toInt() - b.getShort(wav.size - 2).toInt()) < 20)
    }
}

/** Also executable with java -cp <core + tests + kotlin runtime> ...PrismaAudioChecksKt. */
fun main() = PrismaAudioChecks.run()
