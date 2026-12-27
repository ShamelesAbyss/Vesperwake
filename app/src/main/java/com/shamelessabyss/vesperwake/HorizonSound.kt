// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.AudioChannel
import com.shamelessabyss.vesperwake.core.AudioSettings
import com.shamelessabyss.vesperwake.core.GlassCue
import com.shamelessabyss.vesperwake.core.PositionalAudio
import com.shamelessabyss.vesperwake.core.StereoGains

/** One listener per field. Only presented HZN1 and GAT1 positions are sources,
 * never a pin or a distant screen projection. No timer or looping voice. */
internal class HorizonSound {
    data class Cue(val nativeId:Int,val fallback:GlassCue,val level:Float,val dx:Float,val dy:Float) {
        // Both playback owners already apply master and SFX. Also honor ambience
        // for these environmental one-shots, without scaling a slider twice.
        fun gain(settings:AudioSettings):Float =
            if(settings.effective(AudioChannel.SFX)<=0f) 0f else level*settings.ambience.coerceIn(0,100)/100f

        fun weights(gain:Float):StereoGains {
            val pan=PositionalAudio.gains(dx.toDouble(),dy.toDouble())
            return StereoGains(pan.leftAt(gain),pan.rightAt(gain))
        }
    }

    private var session=0L
    private var sampled=0L
    private var lastVoice=-1L
    private var quietSince=0L
    private var inside=0
    private val heard=LongArray(9)
    private var chapelSince=-1L
    private var lastChapel=-1L
    private var rang=false
    private var gateX=Int.MIN_VALUE
    private var gateFloor=0
    private var lastGate=-1L

    private fun busy(scene:LeviathanScene?)=scene!=null && (
        scene.riposte>0 || scene.recovery>0 || scene.evading ||
        scene.patrol(0)?.hostile==true || scene.patrol(1)?.hostile==true)

    // Listen from the chamber keystone, never the surface entrance. Delay
    // until a placement impact has decayed. Combat consumes this arrival.
    private fun chapel(road:WaterRoad,tick:Long,x:Double,y:Double,muted:Boolean):Cue? {
        val survey=road.sites
        val site=survey?.current
        val mark=if(site?.code=='2')road.landmarks.firstOrNull { it.slot==1 } else null
        if(site==null || mark==null || !mark.known || !mark.restored || mark.x!=site.x ||
            mark.y>=site.y || survey.mask and 2==0 || !road.expedition ||
            kotlin.math.abs(x-site.x-.5)>4.5 || kotlin.math.abs(y-site.y+.72)>3.0){
            chapelSince=-1L
            return null
        }
        if(chapelSince<0L){
            chapelSince=tick
            rang=false
        }
        if(muted)rang=true
        if(rang || tick-chapelSince<24L)return null
        rang=true
        if(tick-chapelSince>60L || lastVoice>=0 && tick-lastVoice<300 ||
            lastChapel>=0 && tick-lastChapel<1200)return null
        lastVoice=tick
        lastChapel=tick
        return Cue(EidolithNativeRuntime.SOUND_BELL,GlassCue.ARCH,.34f,
            (site.x+.5-x).toFloat(),(site.y-2.5-y).toFloat())
    }

    // Track the physical visit even when arrival is silent. Only actual
    // movement rearms the listener, so a missing GAT1 sample or a repair
    // cannot play the cue twice.
    private fun doorway(rooms:List<Gatehouse>,x:Double,y:Double):Gatehouse? {
        if(gateX!=Int.MIN_VALUE && kotlin.math.abs(x-gateX-.5)<8.0 &&
            kotlin.math.abs(y-gateFloor+.72)<4.0)return null
        gateX=Int.MIN_VALUE
        for(i in rooms.indices) {
            val room=rooms[i]
            if(kotlin.math.abs(x-room.center-.5)>4.0 || kotlin.math.abs(y-room.floor+.72)>2.0)continue
            gateX=room.center
            gateFloor=room.floor
            return room.takeIf { it.stage==2 && it.service in 2..3 && it.fitted==511 && it.faults==0 }
        }
        return null
    }

    fun approach(road:WaterRoad,tick:Long,x:Double,y:Double,scene:LeviathanScene?,
                 rooms:List<Gatehouse> = emptyList(),drum:Int=0):Cue? {
        if(road.session<=0 || tick<0 || !x.isFinite() || !y.isFinite())return null
        if(road.session!=session || tick<sampled) {
            session=road.session
            sampled=tick
            quietSince=tick
            inside=0
            lastVoice=-1L
            chapelSince=-1L
            lastChapel=-1L
            heard.fill(-1L)
            lastGate=-1L
            gateX=Int.MIN_VALUE
            doorway(rooms,x,y) // Reopening inside is not a fresh arrival.
            return null
        }
        // Sample ordinary arrivals at 10 Hz. A fast pick can finish in
        // four ticks. Inspect its first visible load immediately, once per
        // simulation tick, with the same voice budget and combat vetoes.
        if(tick==sampled || tick-sampled<6 && (drum==0 || lastVoice>=0 && tick-lastVoice<300))return null
        sampled=tick
        val gate=doorway(rooms,x,y)
        val wild=road.wild
        val roots=road.roots
        val danger=wild==null || wild[0]!=0x574c4431 || wild[14]!=0 || wild[26]==90 ||
            wild[5] in 8..9 || roots==null || roots.dead || roots.guarding>0
        if(!road.surfaceVisible(y)) {
            quietSince=tick
            val muted=danger || busy(scene)
            val tone=chapel(road,tick,x,y,muted)
            if(tone!=null || drum==0 || muted || lastVoice>=0 && tick-lastVoice<300)return tone
            // The painter returns a side only for a visible paid drum under
            // real load. No sound backlog after a strike or an obscured room.
            val site=road.sites?.current ?: return null
            if(site.code!='8' || drum !in -1..1 || !road.expedition)return null
            lastVoice=tick
            return Cue(EidolithNativeRuntime.SOUND_CRAFT,GlassCue.CRAFT,.22f,
                (site.x+.5+2*drum-x).toFloat(),(site.y-1.5-y).toFloat())
        }
        chapelSince=-1L
        if(danger) {
            quietSince=tick
            return null
        }
        if(tick-quietSince<60)return null
        var occupied=0
        var nearest:HorizonMark?=null
        var best=Double.POSITIVE_INFINITY
        var dx=0.0
        var dy=0.0
        for(i in road.landmarks.indices) {
            val mark=road.landmarks[i]
            // The live mill, pilot channel and stored water have their own
            // position and lifetime in RESONANCE. Never layer another wheel.
            val lamp=mark.known && mark.restored && (mark.socket==-1 || mark.socket==1) &&
                (mark.slot==0 || mark.slot==3 || mark.slot==4 || mark.slot==8)
            if(!lamp && mark.slot!=1 && mark.slot !in 5..8)continue
            val u=mark.x+.5-x + if(lamp) mark.socket*2.0 else 0.0
            val v=mark.y-y - when {
                lamp -> 3.5 // Center of the paid block at floor − 4.
                mark.slot==5 || mark.slot==6 -> 2.5
                else -> .5
            }
            val distance=u*u+v*v
            val bit=1 shl mark.slot
            if(inside and bit!=0) {
                if(distance<13*13)occupied=occupied or bit
                continue
            }
            if(distance>9*9)continue
            // Consume the entire arrival together, including a second nearby
            // site or one muted by combat. Never queue a delayed chorus.
            occupied=occupied or bit
            val last=heard[mark.slot]
            if(last>=0 && tick-last<1200 || distance>=best)continue
            best=distance
            nearest=mark
            dx=u
            dy=v
        }
        inside=occupied
        if(nearest==null && gate==null)return null
        if(lastVoice>=0 && tick-lastVoice<300 || busy(scene))return null
        if(nearest==null) {
            val room=gate ?: return null
            if(lastGate>=0 && tick-lastGate<1200)return null
            lastVoice=tick
            lastGate=tick
            return Cue(EidolithNativeRuntime.SOUND_ECHO,GlassCue.HOME_TONE,.24f,
                (room.center+.5-x).toFloat(),(room.floor-1.5-y).toFloat())
        }
        val source=nearest
        heard[source.slot]=tick
        lastVoice=tick
        val bell=source.slot==5 || source.slot==6
        val fallback=when {
            bell -> GlassCue.ARCH
            source.slot==1 || source.slot==7 -> GlassCue.ECHO
            source.restored -> GlassCue.LAMP_SETTLE
            else -> GlassCue.LUMEN
        }
        val level=when {
            bell -> if(source.restored).51f else .36f
            source.restored -> .43f
            else -> .32f
        }
        return Cue(if(bell)EidolithNativeRuntime.SOUND_BELL else EidolithNativeRuntime.SOUND_ECHO,
            fallback,level,dx.toFloat(),dy.toFloat())
    }
}
