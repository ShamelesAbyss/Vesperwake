package com.shamelessabyss.vesperwake

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import com.shamelessabyss.vesperwake.core.AtomicCueCache
import com.shamelessabyss.vesperwake.core.ChimeSynthesis
import com.shamelessabyss.vesperwake.core.EffectWarmup
import com.shamelessabyss.vesperwake.core.GlassCue
import com.shamelessabyss.vesperwake.core.Moonwake
import com.shamelessabyss.vesperwake.core.MoonwakeSynthesis
import java.util.concurrent.Executors

/** Optional local effects and one quiet background stream. All state mutations are on main. */
internal class GlassSound(context:Context) {
    private enum class Focus { CUE, SCORE }
    private val handler=Handler(Looper.getMainLooper())
    private val io=Executors.newSingleThreadExecutor()
    private val preferences=context.getSharedPreferences("vesper_audio",Context.MODE_PRIVATE)
    private val manager=context.getSystemService(AudioManager::class.java)
    private val cache=context.cacheDir
    private val attrs=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val pool=SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
    private val ready=HashSet<Int>()
    private val effects=IntArray(GlassCue.entries.size)
    private val effectWarmup=EffectWarmup()
    private val themes=IntArray(Moonwake.entries.size) // 0 absent; -1 generation pending.
    private var active=false
    private var closed=false
    private var desired=Moonwake.QUIET
    private var playing=Moonwake.QUIET
    private var stream=0
    private var kind:Focus?=null
    private var request:AudioFocusRequest?=null
    private var generation=0L
    private var canPlay=false
    private var mutedBySystem=false
    var enabled=preferences.getBoolean("cues_enabled",false); private set

    private val releaseCueFocus=Runnable { if(kind==Focus.CUE) dropFocus() }

    init {
        pool.setOnLoadCompleteListener { _,id,status ->
            if(closed || id<=0) return@setOnLoadCompleteListener
            if(status==0) {
                ready.add(id)
                if(themes[desired.ordinal]==id) syncScore()
            } else {
                val mood=themes.indexOf(id)
                if(mood>=0) {
                    themes[mood]=-2
                    pool.unload(id)
                }
            }
        }
    }

    private fun warmEffectsIfEnabled() {
        if(closed || !effectWarmup.claim(active,enabled)) return
        io.execute {
            for(cue in GlassCue.entries) {
                val file=runCatching {
                    AtomicCueCache.publish(cache.toPath(),"vesper-glass-v1-${cue.name}.wav",ChimeSynthesis.encode(cue)).toFile()
                }.getOrNull() ?: continue
                handler.post { if(!closed) effects[cue.ordinal]=pool.load(file.path,1) }
            }
        }
    }

    /** Snapshot on main; readiness and stream admission are not audibility claims. */
    fun diagnostics():String=AudioDiagnosticText.describe(enabled,
        effects.count { it>0 && it in ready },effects.size,desired,
        playing.takeIf { stream!=0 && it!=Moonwake.QUIET },mutedBySystem || (request!=null && !canPlay))

    fun toggle():Boolean {
        enabled=!enabled
        preferences.edit().putBoolean("cues_enabled",enabled).apply()
        if(!enabled) stopAll() else { mutedBySystem=false; warmEffectsIfEnabled(); syncScore() }
        return enabled
    }

    fun score(cue:Moonwake) {
        if(desired==cue) return
        desired=cue
        // A later change back to this mood can retry a failed asset; a callback never self-retries.
        if(themes[cue.ordinal]==-2) themes[cue.ordinal]=0
        syncScore()
    }

    fun echo(tone:Int) = playWithRate(GlassCue.ECHO,1f+tone.coerceIn(0,6)*.075f)
    fun play(cue:GlassCue) = playWithRate(cue,1f)
    private fun playWithRate(cue:GlassCue,rate:Float) {
        if(closed || !enabled || !active || mutedBySystem) return
        val id=effects[cue.ordinal]
        if(id !in ready || (!canPlay && !focus(Focus.CUE))) return
        pool.play(id,.42f,.42f,1,0,rate)
        if(kind==Focus.CUE) {
            handler.removeCallbacks(releaseCueFocus)
            handler.postDelayed(releaseCueFocus,ChimeSynthesis.focusHoldMillis(cue,rate))
        }
    }

    private fun focus(wanted: Focus):Boolean {
        if(kind==wanted) return canPlay
        dropFocus()
        if(mutedBySystem) return false
        val ticket=++generation
        val newRequest=AudioFocusRequest.Builder(if(wanted==Focus.SCORE) AudioManager.AUDIOFOCUS_GAIN
            else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                if(ticket==generation && kind==wanted && request!=null && !closed) when {
                    change==AudioManager.AUDIOFOCUS_GAIN -> {
                        mutedBySystem=false; canPlay=true; syncScore()
                    }
                    change<0 -> {
                        canPlay=false
                        pool.autoPause(); stopScore()
                        if(change==AudioManager.AUDIOFOCUS_LOSS) {
                            mutedBySystem=true
                            dropFocus()
                        }
                    }
                }
            },handler).build()
        val granted=runCatching { manager?.requestAudioFocus(newRequest)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED }.getOrDefault(false)
        if(granted) { request=newRequest; kind=wanted; canPlay=true }
        return granted
    }

    private fun dropFocus() {
        handler.removeCallbacks(releaseCueFocus)
        val old=request
        request=null; kind=null; canPlay=false; generation++
        if(old!=null) manager?.abandonAudioFocusRequest(old)
    }

    private fun syncScore() {
        if(closed || !active || !enabled || mutedBySystem) return
        if(desired==Moonwake.QUIET) {
            stopScore()
            if(kind==Focus.SCORE) dropFocus()
            return
        }
        if(stream!=0 && playing==desired) return
        val cue=desired
        val id=themes[cue.ordinal]
        if(id==0) {
            themes[cue.ordinal]=-1
            io.execute {
                val newFile=runCatching {
                    // Bounded original generated loops; only the selected mood occupies a playing stream.
                    AtomicCueCache.publish(cache.toPath(),"vesper-moonwake-v1-${cue.name}.wav",MoonwakeSynthesis.encode(cue)).toFile()
                }.getOrNull()
                handler.post {
                    if(closed) return@post
                    themes[cue.ordinal]=if(newFile==null) -2 else pool.load(newFile.path,1).takeIf { it!=0 } ?: -2
                }
            }
            return
        }
        if(id !in ready || !focus(Focus.SCORE)) return
        handoffScore(cue)
    }

    /** Called only after exact desired sample and SCORE focus are currently admitted on main. */
    private fun handoffScore(cue:Moonwake) {
        val old=playing
        stopScore()
        // Never schedule two ambient streams. If replacement is refused, try restoring once.
        if(!startLoadedScore(cue) && !startLoadedScore(old)) dropFocus()
    }

    private fun startLoadedScore(cue:Moonwake):Boolean {
        if(cue==Moonwake.QUIET || kind!=Focus.SCORE || !canPlay) return false
        val id=themes[cue.ordinal]
        if(id !in ready) return false
        stream=pool.play(id,cue.gain,cue.gain,2,-1,1f)
        if(stream!=0) playing=cue
        return stream!=0
    }

    private fun stopScore() {
        if(stream!=0) pool.stop(stream)
        stream=0; playing=Moonwake.QUIET
    }

    fun resume() { active=true; mutedBySystem=false; warmEffectsIfEnabled(); syncScore() }
    fun pause() { active=false; stopAll() }

    private fun stopAll() {
        pool.autoPause(); stopScore(); dropFocus()
    }
    fun close() {
        if(closed) return
        pause(); closed=true; io.shutdown(); pool.release()
    }
}
