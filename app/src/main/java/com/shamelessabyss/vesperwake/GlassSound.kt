package com.shamelessabyss.vesperwake

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import com.shamelessabyss.vesperwake.core.ChimeSynthesis
import com.shamelessabyss.vesperwake.core.GlassCue
import java.io.File
import java.util.concurrent.Executors

/** Local, optional short cues. Public methods and load callbacks are main-thread owned. */
internal class GlassSound(context:Context) {
    private val handler=Handler(Looper.getMainLooper())
    private val io=Executors.newSingleThreadExecutor()
    private val preferences=context.getSharedPreferences("vesper_audio",Context.MODE_PRIVATE)
    private val manager=context.getSystemService(AudioManager::class.java)
    private val attrs=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val pool=SoundPool.Builder().setMaxStreams(3).setAudioAttributes(attrs).build()
    private val ready=HashSet<Int>()
    private val ids=IntArray(GlassCue.entries.size)
    private var active=false
    private var hold=false
    private var closed=false
    var enabled=preferences.getBoolean("cues_enabled",false); private set
    private val releaseFocus=Runnable {
        if(hold) manager?.abandonAudioFocusRequest(focus())
        hold=false
    }
    private var focusRequest:AudioFocusRequest?=null
    private fun focus():AudioFocusRequest {
        focusRequest?.let { return it }
        return AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener({ change ->
                if(change<0 && !closed) {
                    pool.autoPause()
                    releaseFocus.run()
                }
            },handler).build().also { focusRequest=it }
    }
    init {
        pool.setOnLoadCompleteListener { _,id,status -> if(!closed && status==0) ready.add(id) }
        val sandbox=context.cacheDir
        io.execute {
            // Only these short generated files are ever written; no media permissions.
            for(cue in GlassCue.entries) {
                val blob=runCatching {
                    File(sandbox,"vesper-glass-v1-${cue.name}.wav").also { it.writeBytes(ChimeSynthesis.encode(cue)) }
                }.getOrNull() ?: continue
                handler.post { if(!closed) ids[cue.ordinal]=pool.load(blob.path,1) }
            }
        }
    }
    fun toggle():Boolean {
        enabled=!enabled
        preferences.edit().putBoolean("cues_enabled",enabled).apply()
        if(!enabled) stop()
        return enabled
    }
    fun play(cue:GlassCue) {
        if(closed || !enabled || !active) return
        val id=ids[cue.ordinal]
        if(id==0 || id !in ready) return
        if(!hold) hold=manager?.requestAudioFocus(focus())==AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if(!hold) return
        pool.play(id,.42f,.42f,1,0,1f)
        handler.removeCallbacks(releaseFocus)
        handler.postDelayed(releaseFocus,400)
    }
    fun resume() { active=true }
    fun pause() { active=false; stop() }
    private fun stop() {
        handler.removeCallbacks(releaseFocus)
        pool.autoPause()
        releaseFocus.run()
    }
    fun close() {
        if(closed) return
        pause(); closed=true
        io.shutdown()
        pool.release()
    }
}
