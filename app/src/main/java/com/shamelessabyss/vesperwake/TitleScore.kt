// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.util.Log
import com.shamelessabyss.vesperwake.core.AudioChannel
import com.shamelessabyss.vesperwake.core.AudioSettings
import com.shamelessabyss.vesperwake.core.CinematicStart
import kotlin.math.abs

/** One compressed stream owned by GlassSound's focus, lifecycle and route policy.
 * The picture clock is authoritative, including software recovery and seeking. */
internal class TitleScore(
    private val app:Context,
    private val handler:Handler,
    private val attributes:AudioAttributes
) {
    private var source:String?=null
    private var clock:(()->Int)?=null
    private var player:MediaPlayer?=null
    private var ready=false
    private var running=false
    private var audible=false
    private var seeking=false
    private var primeMs=0
    private var seekRetries=0
    private var seekStarted=0L
    private var gain=0f
    private var drift=0
    private var rate=1f
    private var adjustRate=true
    // Never call setPlaybackParams on a paused player (it starts playback).
    private fun pace(p:MediaPlayer,target:Float) {
        if(!adjustRate || !running || abs(rate-target)<.004f)return
        try {
            p.playbackParams=p.playbackParams.setPitch(1f).setSpeed(target)
            rate=target
        } catch(_:RuntimeException) { adjustRate=false }
    }
    private var failed=false
    private val channel get()=if(clock==null)AudioChannel.MUSIC else AudioChannel.CINEMATIC
    private val monitor=object:Runnable {
        override fun run() {
            val p=player ?: return
            if(!running || !ready || seeking)return
            val time=clock?.invoke() ?: return
            if(time<0) { pause();return }
            guarded {
                val delta=p.currentPosition-time
                // A late frame must not restart Vorbis playback. Slew slowly
                // at constant pitch. Seek only after a sustained discontinuity.
                drift=when {
                    delta>500 -> maxOf(0,drift)+1
                    delta< -500 -> minOf(0,drift)-1
                    else -> 0
                }
                if(abs(drift)>=3 && time<29_500){
                    Log.i("VesperScore","realign_ms=$delta")
                    pace(p,1f)
                    align(p,time)
                } else {
                    pace(p,if(abs(delta)<55)1f else 1f-(delta/4000f).coerceIn(-.035f,.035f))
                    handler.postDelayed(this,400)
                }
            }
        }
    }

    fun choose(movieClock:(()->Int)?,resumeMs:Int=0) {
        val next=if(movieClock==null)"house-at-the-rainline.ogg" else "well-of-stars.ogg"
        if(source!=next || movieClock!=null)release()
        source=next
        clock=movieClock
        primeMs=if(clock==null)0 else resumeMs.coerceAtLeast(0)
        failed=false
    }
    fun wanted(settings:AudioSettings)=source!=null && !failed && settings.effective(channel)>0f
    fun sync(settings:AudioSettings,route:Float) {
        if(!wanted(settings)){release();return}
        gain=settings.effective(channel)*route*.84f
        guarded {
            val live=player
            if(live!=null){
                if(audible)live.setVolume(gain,gain)
                if(ready && !running && !seeking)begin(live)
                return@guarded
            }
            rate=1f
            adjustRate=true
            val p=MediaPlayer()
            player=p
            p.setAudioAttributes(attributes)
            app.assets.openFd(checkNotNull(source)).use { fd ->
                p.setDataSource(fd.fileDescriptor,fd.startOffset,fd.length)
            }
            p.isLooping=clock==null
            p.setOnPreparedListener { current ->
                if(player===current)guarded {
                    ready=true
                    // Seek while the picture decoder is still behind its cover.
                    // Playback remains gated on the first presented video frame.
                    if(primeMs>0 && (clock?.invoke() ?: 0)<0)align(current,primeMs)
                    else if(gain>0f)begin(current)
                }
            }
            p.setOnSeekCompleteListener { current ->
                if(player===current && seeking)guarded {
                    seeking=false
                    if(gain>0f && (clock?.invoke() ?: 0)>=0){
                        val elapsed=android.os.SystemClock.uptimeMillis()-seekStarted
                        play(current,elapsed)
                    }
                }
            }
            p.setOnErrorListener { current,what,extra ->
                if(player===current)fail("decoder $what/$extra")
                true
            }
            p.prepareAsync()
        }
    }

    private fun begin(p:MediaPlayer){
        val time=clock?.invoke()
        if(time==null)play(p)
        else if(time>=0) {
            if(abs(p.currentPosition-time)<=if(primeMs>0)210 else 95)play(p) else align(p,time)
        }
    }
    private fun align(p:MediaPlayer,time:Int){
        handler.removeCallbacks(monitor)
        drift=0
        seeking=true
        seekStarted=android.os.SystemClock.uptimeMillis()
        p.seekTo(time.coerceIn(0,(p.duration-1).coerceAtLeast(0)).toLong(),MediaPlayer.SEEK_CLOSEST)
    }
    private fun play(p:MediaPlayer,seekMs:Long=0){
        // Starting a cold audio route can block long after a successful seek.
        // Keep this same decoder running through any corrections, and sample
        // both clocks *after* start before opening its output.
        if(!running){
            p.setVolume(0f,0f)
            p.start()
            running=true
        }
        val audio=p.currentPosition
        val picture=clock?.invoke()
        if(picture!=null && !audible){
            when(val target=CinematicStart.next(picture,audio,seekRetries,seekMs)){
                CinematicStart.WAIT -> { pause();return }
                CinematicStart.STOP -> { fail("startup sync audio=$audio picture=$picture");return }
                CinematicStart.OPEN -> Unit
                else -> {
                    Log.i("VesperScore","muted align audio=$audio picture=$picture")
                    seekRetries++
                    align(p,target)
                    return
                }
            }
        }
        p.setVolume(gain,gain)
        audible=true
        primeMs=0
        seekRetries=0
        Log.i("VesperScore","playing $source at_ms=$audio picture_ms=$picture")
        if(clock!=null)handler.postDelayed(monitor,480)
    }
    fun pause(){
        handler.removeCallbacks(monitor)
        gain=0f
        audible=false
        seekRetries=0
        if(running)guarded {player?.let { pace(it,1f); it.pause() }}
        running=false
    }
    fun release(){
        handler.removeCallbacks(monitor)
        val p=player
        player=null
        audible=false
        ready=false
        seeking=false
        seekRetries=0
        running=false
        drift=0
        gain=0f
        p?.release()
    }
    fun clear(){release();source=null;clock=null}
    private fun fail(reason:String){
        Log.w("VesperScore","$source $reason")
        failed=true
        release()
    }
    private inline fun guarded(action:()->Unit) {
        try {action()} catch(error:Exception){fail(error.javaClass.simpleName)}
    }
}
