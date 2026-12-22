// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.util.Log
import com.shamelessabyss.vesperwake.core.AudioChannel
import com.shamelessabyss.vesperwake.core.AudioSettings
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
    private var seeking=false
    private var gain=0f
    private var drift=false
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
                // A single late display callback must never interrupt the score.
                if(abs(delta)>155 && drift && time<29_850){
                    Log.i("VesperScore","realign_ms=$delta")
                    align(p,time)
                } else {
                    drift=abs(delta)>155
                    handler.postDelayed(this,480)
                }
            }
        }
    }

    fun choose(movieClock:(()->Int)?) {
        val next=if(movieClock==null)"house-at-the-rainline.ogg" else "well-of-stars.ogg"
        if(source!=next || movieClock!=null)release()
        source=next
        clock=movieClock
        failed=false
    }
    fun wanted(settings:AudioSettings)=source!=null && !failed && settings.effective(channel)>0f
    fun sync(settings:AudioSettings,route:Float) {
        if(!wanted(settings)){release();return}
        gain=settings.effective(channel)*route*.84f
        guarded {
            val live=player
            if(live!=null){
                live.setVolume(gain,gain)
                if(ready && !running && !seeking)begin(live)
                return@guarded
            }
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
                    if(gain>0f)begin(current)
                }
            }
            p.setOnSeekCompleteListener { current ->
                if(player===current && seeking)guarded {
                    seeking=false
                    if(gain>0f)play(current)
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
        else if(time>=0)align(p,time)
    }
    private fun align(p:MediaPlayer,time:Int){
        handler.removeCallbacks(monitor)
        drift=false
        seeking=true
        p.seekTo(time.coerceIn(0,(p.duration-1).coerceAtLeast(0)).toLong(),MediaPlayer.SEEK_CLOSEST)
    }
    private fun play(p:MediaPlayer){
        p.setVolume(gain,gain)
        p.start()
        running=true
        Log.i("VesperScore","playing $source at_ms=${p.currentPosition} picture_ms=${clock?.invoke()}")
        if(clock!=null)handler.postDelayed(monitor,480)
    }
    fun pause(){
        handler.removeCallbacks(monitor)
        gain=0f
        if(running)guarded {player?.pause()}
        running=false
    }
    fun release(){
        handler.removeCallbacks(monitor)
        val p=player
        player=null
        ready=false
        seeking=false
        running=false
        drift=false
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
