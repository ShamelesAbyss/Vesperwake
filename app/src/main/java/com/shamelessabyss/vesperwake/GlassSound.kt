package com.shamelessabyss.vesperwake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.shamelessabyss.vesperwake.core.AudioChannel
import com.shamelessabyss.vesperwake.core.AudioEnvironment
import com.shamelessabyss.vesperwake.core.AudioEvent
import com.shamelessabyss.vesperwake.core.AudioFocusState
import com.shamelessabyss.vesperwake.core.AudioMusic
import com.shamelessabyss.vesperwake.core.AudioPolicy
import com.shamelessabyss.vesperwake.core.AudioSettings
import com.shamelessabyss.vesperwake.core.Biome
import com.shamelessabyss.vesperwake.core.AtomicCueCache
import com.shamelessabyss.vesperwake.core.ChimeSynthesis
import com.shamelessabyss.vesperwake.core.EffectWarmup
import com.shamelessabyss.vesperwake.core.GlassCue
import com.shamelessabyss.vesperwake.core.FootstepAudio
import com.shamelessabyss.vesperwake.core.LandingAudio
import com.shamelessabyss.vesperwake.core.Moonwake
import com.shamelessabyss.vesperwake.core.PositionalAudio
import com.shamelessabyss.vesperwake.core.PrismaAmbience
import com.shamelessabyss.vesperwake.core.PrismaSynthesis
import com.shamelessabyss.vesperwake.core.StereoGains
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.Weather
import java.io.File
import java.util.concurrent.Executors

/** The only native playback owner. Construct and call on main; no service/background audio. */
internal class GlassSound(context: Context, private val titleOnly:Boolean=false) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val preferences = app.getSharedPreferences("vesper_audio", Context.MODE_PRIVATE)
    private val manager = app.getSystemService(AudioManager::class.java)
    private val cache = File(app.cacheDir, "prisma-audio-v2").apply { mkdirs() }
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    // SoundPool is exclusively short one-shot PCM, not long-form or looped music.
    private val pool = SoundPool.Builder().setMaxStreams(MAX_EFFECTS).setAudioAttributes(attrs).build()
    private val score = if(titleOnly) TitleScore(app,handler,attrs) else null
    private val effectWarmup = EffectWarmup()
    private val effects = IntArray(GlassCue.entries.size)
    private val ready = HashSet<Int>()
    private data class Effect(val id: Int, val expires: Long, val weights: StereoGains)
    private data class Voice(val player: MediaPlayer, val key: String, val baseGain: Float, var level: Float = 0f)
    private val fileJobs = HashMap<String, MutableMap<AudioChannel, (File?) -> Unit>>()
    private val liveEffects = ArrayList<Effect>(MAX_EFFECTS)
    private val lastCue = LongArray(GlassCue.entries.size) { Long.MIN_VALUE }
    private val policy = AudioPolicy()
    private var settings = readPreferences()
    private var closed = false
    private var focusRequest: AudioFocusRequest? = null
    private var focusEpoch = 0L
    private var desired = AudioEnvironment.SILENT
    private var legacyScore: Moonwake? = null
    private val music = StreamingLayer(AudioChannel.MUSIC)
    private val ambience = StreamingLayer(AudioChannel.AMBIENCE)
    private var musicGain = 0f
    private var ambienceGain = 0f
    private var sfxGain = settings.effective(AudioChannel.SFX)
    private var lastTick = 0L
    private var ticking = false
    private var receiverRegistered = false
    private var devicesRegistered = false
    val enabled: Boolean get() = settings.enabled

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && !closed) {
                blockNoisyRoute()
            }
        }
    }
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refreshRouteGain()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            val privateOutputRemoved = removedDevices?.any { it.isSink && it.type in PRIVATE_OUTPUTS } == true
            if (privateOutputRemoved) onPrivateOutputRemoved()
            else refreshRouteGain()
        }
    }
    private val idleFocus = Runnable {
        pruneEffects()
        if (!hasDesiredStreams() && liveEffects.isEmpty()) { suspendPlayback(); abandonFocus() }
    }
    private val fadeTick = object : Runnable {
        override fun run() {
            ticking = false
            if (closed || !policy.canPlay || !settings.enabled) return
            val now = SystemClock.uptimeMillis()
            val elapsed = if (lastTick == 0L) 40L else (now - lastTick).coerceIn(0L, 100L)
            lastTick = now
            musicGain = AudioPolicy.ramp(musicGain, settings.effective(AudioChannel.MUSIC), elapsed, 250)
            ambienceGain = AudioPolicy.ramp(ambienceGain, settings.effective(AudioChannel.AMBIENCE), elapsed, 250)
            sfxGain = AudioPolicy.ramp(sfxGain, settings.effective(AudioChannel.SFX), elapsed, 250)
            music.tick(elapsed, musicGain)
            ambience.tick(elapsed, ambienceGain)
            updateEffectVolumes()
            if (music.needsTick() || ambience.needsTick() ||
                musicGain != settings.effective(AudioChannel.MUSIC) ||
                ambienceGain != settings.effective(AudioChannel.AMBIENCE) ||
                sfxGain != settings.effective(AudioChannel.SFX)) scheduleTick()
            if (!hasDesiredStreams() && !music.hasVoices() && !ambience.hasVoices()) scheduleIdleFocus()
        }
    }

    init {
        assertMain()
        // Write new defaults once, but preserve an explicitly stored cues_enabled=false.
        persist(settings)
        // Observe headphone removal while paused too; observing routes never grants playback.
        registerRoutes()
        pool.setOnLoadCompleteListener { _, id, status ->
            handler.post { if (!closed && status == 0) ready.add(id) }
        }
    }

    fun title(resumeMs:Int=0,clock:(()->Int)?=null) {
        assertMain()
        if(closed)return
        settings=readPreferences()
        score?.choose(clock,resumeMs)
        sync()
    }

    fun pictureReady() {
        assertMain()
        if(!closed && titleOnly)sync()
    }

    fun clearTitle() {
        score?.clear()
        if(!closed && titleOnly)abandonFocus(resetPolicy=policy.canPlay)
    }

    private fun warmEffectsIfEnabled() {
        if(titleOnly)return
        if(closed || !effectWarmup.claim(policy.foreground,enabled)) return
        io.execute {
            for(cue in GlassCue.entries) {
                val file=runCatching {
                    AtomicCueCache.publish(cache.toPath(),"vesper-glass-v1-${cue.name}.wav",ChimeSynthesis.encode(cue)).toFile()
                }.getOrNull() ?: continue
                handler.post { if(!closed) effects[cue.ordinal]=pool.load(file.path,1) }
            }
        }
    }

    fun readSettings(): AudioSettings { assertMain(); return settings }
    fun diagnostics():String {
        assertMain()
        return "Sound: native SoundPool / streaming MediaPlayer\n" +
            "Enabled: ${settings.enabled}; focus: ${policy.focus}; foreground: ${policy.foreground}; route blocked: ${policy.routeBlocked}\n" +
            "Scene: ${desired.music}/${desired.ambience}; active effect handles: ${liveEffects.size}/$MAX_EFFECTS\n" +
            "Music: ${music.diagnostics()}\n" +
            "Volumes: master ${settings.master}, music ${settings.music}, ambience ${settings.ambience}, SFX ${settings.sfx}\n" +
            "Stream state is not proof of audible output; no audio latency or underrun measurement is claimed."
    }

    fun updateSettings(value: AudioSettings) {
        assertMain()
        if (closed) return
        settings = value.sanitized()
        persist(settings)
        if (!settings.enabled || settings.master == 0) {
            stopPlayback()
            return
        }
        if (settings.sfx == 0) stopEffects()
        warmEffectsIfEnabled()
        sync()
        scheduleTick()
    }

    fun setVolume(channel: AudioChannel, percent: Int) = updateSettings(settings.withVolume(channel, percent))
    fun toggle(): Boolean {
        updateSettings(settings.copy(enabled = !settings.enabled))
        return settings.enabled
    }

    /** Worker admission is authoritative; omitted admissions retain the original PRISMA context API. */
    fun environment(day: Double, weather: Weather, underground: Boolean = false, biome: Biome? = null,
        admittedCue: Moonwake? = null) {
        setEnvironment(AudioEnvironment.from(day, weather, underground, admittedCue, biome))
    }

    fun setEnvironment(value: AudioEnvironment) {
        assertMain()
        if (closed || (legacyScore == null && desired == value)) return
        legacyScore = null
        desired = value
        sync()
    }

    /** Compatible legacy API: its original four-second composition is streamed unchanged. */
    fun score(cue: Moonwake) {
        assertMain()
        if (closed || legacyScore == cue) return
        legacyScore = cue
        desired = AudioEnvironment.SILENT
        sync()
    }

    fun event(value: AudioEvent) = play(value.cue)
    fun mine(material: Tile) = play(when (material) {
        Tile.MOSS -> GlassCue.MOSS
        Tile.EARTH -> GlassCue.EARTH
        Tile.LUMEN -> GlassCue.LUMEN
        else -> GlassCue.STONE
    })
    fun echo(tone: Int) = playWithRate(GlassCue.ECHO, 1f + tone.coerceIn(0, 6) * .075f)
    fun play(cue: GlassCue) = playWithRate(cue, 1f)

    /** Original LAND PCM with centered impact weights retained through live volume updates. */
    fun land(incomingVelocity: Double) = playWithRate(GlassCue.LAND, 1f, LandingAudio.gains(incomingVelocity))

    /** Confirmed world cue; dx/dy are source minus listener in world tiles, not screen pixels. */
    fun playAt(cue: GlassCue, dx: Double, dy: Double) = playWithRate(cue, 1f, PositionalAudio.gains(dx, dy))

    /** An optional scenic cue cannot acquire focus, displace player feedback,
     * or consume the throttle slot for a subsequent action on the same sound. */
    fun landmark(cue:HorizonSound.Cue,gain:Float) =
        playWithRate(cue.fallback,1f,cue.weights(gain),scenic=true)

    private fun playWithRate(cue: GlassCue, rate: Float, weights: StereoGains = StereoGains.UNITY,
                             scenic:Boolean=false) {
        assertMain()
        // Inaudible/invalid offsets must not claim focus, a voice, or the cue's throttle slot.
        if (weights == StereoGains.SILENT) return
        if (closed || settings.effective(AudioChannel.SFX) <= 0f || !policy.foreground || policy.routeBlocked) return
        val sound = effects[cue.ordinal]
        if (sound !in ready) return // No delayed replay of stale gameplay cues.
        val now = SystemClock.uptimeMillis()
        val group = FootstepAudio.throttleCue(cue)
        val interval = when (group) { GlassCue.STEP -> 110L; GlassCue.UI, GlassCue.UI_BACK -> 70L; else -> 45L }
        val previous = lastCue[group.ordinal]
        if (previous != Long.MIN_VALUE && now - previous < interval) return
        if (scenic && !policy.canPlay || !ensureFocus()) return
        pruneEffects()
        if (scenic && liveEffects.size >= MAX_EFFECTS-1) return
        if (liveEffects.size >= MAX_EFFECTS) pool.stop(liveEffects.removeAt(0).id)
        val gain = settings.effective(AudioChannel.SFX) * .55f * policy.routeGain
        val stream = pool.play(sound, weights.leftAt(gain), weights.rightAt(gain), 1, 0, rate.coerceIn(.5f, 2f))
        if (stream != 0) {
            if(!scenic) lastCue[group.ordinal] = now
            liveEffects.add(Effect(stream, now + (cue.frames * 1000f / ChimeSynthesis.RATE / rate).toLong() + 50, weights))
            scheduleIdleFocus()
        }
    }

    fun resume() {
        assertMain()
        if (closed || policy.foreground) return
        policy.resume()
        registerRoutes()
        warmEffectsIfEnabled()
        sync()
    }

    /** Explicit user consent after a noisy route or permanent focus loss, while still foreground. */
    fun resumeAudio() {
        assertMain()
        if (closed || !policy.foreground) return
        abandonFocus()
        policy.acknowledgeRoute()
        sync()
    }

    fun pause() {
        assertMain()
        if (closed) return
        policy.pause()
        stopPlayback()
    }

    fun close() {
        assertMain()
        if (closed) return
        pause()
        closed = true
        score?.clear()
        unregisterRoutes()
        io.shutdownNow()
        music.release()
        ambience.release()
        pool.setOnLoadCompleteListener(null)
        pool.release()
        fileJobs.clear()
        handler.removeCallbacksAndMessages(null)
    }

    private fun assertMain() { check(Looper.myLooper() == Looper.getMainLooper()) { "GlassSound must be called on main" } }
    private fun readPreferences(): AudioSettings {
        fun integer(key: String): Int? = if (preferences.contains(key)) runCatching { preferences.getInt(key, 0) }.getOrNull() else null
        val enabled = if (preferences.contains("cues_enabled")) runCatching { preferences.getBoolean("cues_enabled", false) }.getOrDefault(false) else null
        return AudioSettings.fromSaved(enabled, integer("master"), integer("music"), integer("ambience"), integer("sfx"), integer("cinematic"), integer("creatures"))
    }
    private fun persist(value: AudioSettings) {
        preferences.edit().putBoolean("cues_enabled", value.enabled).putInt("master", value.master)
            .putInt("music", value.music).putInt("ambience", value.ambience).putInt("sfx", value.sfx).putInt("cinematic",value.cinematic)
            .putInt("creatures",value.creatures).apply()
    }

    private fun desiredMusic(): AudioMusic? = when (val cue = legacyScore) {
        null -> desired.musicStream
        Moonwake.QUIET -> null
        else -> AudioMusic.MoonwakeScore(cue)
    }

    private fun hasDesiredStreams(): Boolean = settings.enabled && settings.master > 0 &&
        (score?.wanted(settings)==true || (settings.music > 0 && !music.failed && desiredMusic() != null) ||
            (settings.ambience > 0 && !ambience.failed && desired.ambience != PrismaAmbience.SILENT))

    private fun sync() {
        if (closed || !policy.foreground || !settings.enabled || settings.master == 0) return
        if (hasDesiredStreams() && !ensureFocus()) return
        if (!policy.canPlay) return
        if (score!=null) {
            score.sync(settings,policy.routeGain)
            if(!hasDesiredStreams())scheduleIdleFocus()
            return
        }
        val stream = desiredMusic().takeIf { settings.music > 0 }
        if (stream == null) music.target(null)
        else music.target(stream.key, stream.gain) { stream.encode() }
        if (settings.ambience == 0 || desired.ambience == PrismaAmbience.SILENT) ambience.target(null)
        else { val cue = desired.ambience; ambience.target("ambience-${cue.name}", cue.gain) { PrismaSynthesis.encode(cue) } }
        music.resumeVoices()
        ambience.resumeVoices()
        scheduleTick()
        if (!hasDesiredStreams()) scheduleIdleFocus()
    }

    private fun ensureFocus(): Boolean {
        if (policy.canPlay) return true
        if (!policy.canRequestFocus || focusRequest != null) return false
        val ticket = ++focusEpoch
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs).setAcceptsDelayedFocusGain(false).setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener({ change ->
                if (!closed && policy.foreground && ticket == focusEpoch) {
                    when (change) {
                        AudioManager.AUDIOFOCUS_GAIN -> { policy.focusChanged(AudioFocusState.GAIN); refreshRouteGain(); sync() }
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { policy.focusChanged(AudioFocusState.DUCK); refreshRouteGain() }
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { policy.focusChanged(AudioFocusState.TRANSIENT_LOSS); suspendPlayback() }
                        AudioManager.AUDIOFOCUS_LOSS -> {
                            policy.focusChanged(AudioFocusState.PERMANENT_LOSS)
                            suspendPlayback()
                            abandonFocus(resetPolicy = false)
                        }
                    }
                }
            }, handler).build()
        val granted = runCatching { manager?.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED }.getOrDefault(false)
        if (granted) { focusRequest = request; policy.focusChanged(AudioFocusState.GAIN) }
        return granted
    }

    private fun abandonFocus(resetPolicy: Boolean = true) {
        handler.removeCallbacks(idleFocus)
        focusEpoch++
        val old = focusRequest
        focusRequest = null
        if (resetPolicy) policy.abandon()
        if (old != null) runCatching { manager?.abandonAudioFocusRequest(old) }
    }
    private fun scheduleIdleFocus() {
        handler.removeCallbacks(idleFocus)
        handler.postDelayed(idleFocus, 1100)
    }
    private fun scheduleTick() {
        if (!ticking && !closed && policy.canPlay) { ticking = true; handler.postDelayed(fadeTick, 40) }
    }
    private fun suspendPlayback() {
        score?.pause()
        handler.removeCallbacks(fadeTick)
        ticking = false
        lastTick = 0
        stopEffects()
        music.pauseVoices()
        ambience.pauseVoices()
    }
    private fun stopPlayback() {
        score?.release()
        suspendPlayback()
        music.release()
        ambience.release()
        musicGain = 0f
        ambienceGain = 0f
        sfxGain = settings.effective(AudioChannel.SFX)
        val interrupted = policy.focus == AudioFocusState.TRANSIENT_LOSS || policy.focus == AudioFocusState.PERMANENT_LOSS
        abandonFocus(resetPolicy = !interrupted)
    }
    private fun stopEffects() {
        liveEffects.forEach { pool.stop(it.id) }
        liveEffects.clear()
    }
    private fun pruneEffects() {
        val now = SystemClock.uptimeMillis()
        liveEffects.removeAll { it.expires <= now }
    }
    private fun updateEffectVolumes() {
        pruneEffects()
        val gain = sfxGain * .55f * policy.routeGain
        liveEffects.forEach { pool.setVolume(it.id, it.weights.leftAt(gain), it.weights.rightAt(gain)) }
    }
    private fun refreshRouteGain() {
        if (closed || !policy.canPlay) return
        score?.sync(settings,policy.routeGain)
        music.applyGain(musicGain)
        ambience.applyGain(ambienceGain)
        updateEffectVolumes()
        scheduleTick()
    }
    /** Native callback entry point; injectable in instrumentation without claiming a physical route change. */
    internal fun onPrivateOutputRemoved() {
        assertMain()
        if (!closed) blockNoisyRoute()
    }
    private fun blockNoisyRoute() {
        // Latch even while paused; lifecycle resume and settings changes are not route consent.
        policy.noisyRoute()
        suspendPlayback()
        abandonFocus(resetPolicy = false)
    }
    private fun registerRoutes() {
        if (!receiverRegistered) runCatching {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(noisyReceiver, filter)
            receiverRegistered = true
        }
        if (!devicesRegistered && manager != null) runCatching {
            manager?.registerAudioDeviceCallback(deviceCallback, handler)
            devicesRegistered = true
        }
    }
    private fun unregisterRoutes() {
        if (receiverRegistered) runCatching { app.unregisterReceiver(noisyReceiver) }
        if (devicesRegistered) runCatching { manager?.unregisterAudioDeviceCallback(deviceCallback) }
        receiverRegistered = false
        devicesRegistered = false
    }

    /** Single worker, private cache, bounded assets. No networking, recordings, or bundled licenses. */
    private fun requestFile(key: String, channel: AudioChannel, encode: () -> ByteArray, done: (File?) -> Unit) {
        val existing = fileJobs[key]
        if (existing != null) { existing[channel] = done; return }
        fileJobs[key] = mutableMapOf(channel to done)
        io.execute {
            val file = runCatching { cached(key, encode) }.getOrNull()
            handler.post {
                val callbacks = fileJobs.remove(key)
                if (!closed) callbacks?.values?.forEach { it(file) }
            }
        }
    }

    private fun cached(key: String, encode: () -> ByteArray): File {
        val file = File(cache, "$key.wav")
        if (!file.exists() || file.length() < 44) {
            val pending = File(cache, "$key.tmp")
            pending.writeBytes(encode())
            check(pending.renameTo(file)) { "Could not finalize generated audio" }
        }
        return file
    }

    /** At most two MediaPlayers per channel, including a pending prepare. */
    private inner class StreamingLayer(private val channel: AudioChannel) {
        private var current: Voice? = null
        private var outgoing: Voice? = null
        private var pending: MediaPlayer? = null
        private var key: String? = null
        private var epoch = 0L
        var failed = false; private set

        fun target(value: String?, baseGain: Float = 0f, encode: (() -> ByteArray)? = null) {
            if (key == value) return
            key = value
            failed = false
            val ticket = ++epoch
            pending?.let { dispose(it) }; pending = null
            outgoing?.let { dispose(it.player) }; outgoing = null
            if (value == null) {
                outgoing = current
                current = null
                scheduleTick()
                return
            }
            requestFile(value, channel, checkNotNull(encode)) { file ->
                if (!closed && ticket == epoch && key == value) {
                    if (file == null) fail()
                    else prepare(file, baseGain, ticket)
                }
            }
        }

        private fun prepare(file: File, baseGain: Float, ticket: Long) {
            val player = MediaPlayer()
            pending = player
            player.setOnErrorListener { broken, _, _ ->
                if (pending === broken) pending = null
                if (current?.player === broken) current = null
                if (outgoing?.player === broken) outgoing = null
                dispose(broken)
                fail()
                true
            }
            player.setOnPreparedListener { prepared ->
                if (closed || ticket != epoch || pending !== prepared) { dispose(prepared); return@setOnPreparedListener }
                pending = null
                outgoing?.let { dispose(it.player) }
                outgoing = current
                current = Voice(prepared, checkNotNull(key), baseGain)
                if (policy.canPlay && settings.effective(channel) > 0f) {
                    runCatching { prepared.start() }.onFailure { fail() }
                    scheduleTick()
                }
            }
            runCatching {
                player.setAudioAttributes(attrs)
                player.isLooping = true
                player.setVolume(0f, 0f)
                player.setDataSource(file.path)
                player.prepareAsync()
            }.onFailure { pending = null; dispose(player); fail() }
        }

        private fun fail() {
            failed = true
            outgoing?.let { dispose(it.player) }
            outgoing = current
            current = null
            scheduleTick()
            scheduleIdleFocus()
        }

        fun tick(elapsed: Long, gain: Float) {
            current?.let { it.level = AudioPolicy.ramp(it.level, 1f, elapsed) }
            outgoing?.let {
                it.level = AudioPolicy.ramp(it.level, 0f, elapsed)
                if (it.level == 0f) { dispose(it.player); outgoing = null }
            }
            applyGain(gain)
        }
        fun applyGain(gain: Float) {
            for (voice in listOfNotNull(current, outgoing)) {
                val level = (gain * voice.baseGain * voice.level * policy.routeGain).coerceIn(0f, 1f)
                runCatching { voice.player.setVolume(level, level) }
            }
        }
        fun pauseVoices() {
            for (voice in listOfNotNull(current, outgoing)) runCatching { if (voice.player.isPlaying) voice.player.pause() }
        }
        fun resumeVoices() {
            if (!policy.canPlay) return
            for (voice in listOfNotNull(current, outgoing)) runCatching { if (!voice.player.isPlaying) voice.player.start() }
        }
        fun needsTick(): Boolean = outgoing != null || current?.level?.let { it < 1f } == true
        fun hasVoices(): Boolean = current != null || outgoing != null || pending != null
        fun diagnostics(): String = "target=$key; current=${current?.key}; " +
            "playing=${current?.let { runCatching { it.player.isPlaying }.getOrDefault(false) } ?: false}; pending=${pending != null}"
        fun release() {
            epoch++
            pending?.let { dispose(it) }
            current?.let { dispose(it.player) }
            outgoing?.let { dispose(it.player) }
            pending = null; current = null; outgoing = null; key = null; failed = false
        }
        private fun dispose(player: MediaPlayer) {
            runCatching { player.setOnPreparedListener(null); player.setOnErrorListener(null); player.release() }
        }
    }

    companion object {
        private const val MAX_EFFECTS = 6
        private val PRIVATE_OUTPUTS = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET)
    }
}
