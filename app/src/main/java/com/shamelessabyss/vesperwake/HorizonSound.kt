// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.AudioChannel
import com.shamelessabyss.vesperwake.core.AudioSettings
import com.shamelessabyss.vesperwake.core.GlassCue
import com.shamelessabyss.vesperwake.core.PositionalAudio
import com.shamelessabyss.vesperwake.core.StereoGains

/** One listener per field. Only presented HZN1, GAT1 and TRL1 positions are sources,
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
    private var greeting=-1L
    private var acknowledged=false
    private var keeper:Gatehouse?=null
    private var homeSince=-1L
    private var lastHome=-1L
    private var westFir=0
    private var eastFir=0
    private var lastFir=-1L
    private var shelf=0
    private var shelfFloor=0
    private var climbing=false
    private var shelfTick=-1L
    private val skyHeard=LongArray(5)

    private fun busy(scene:LeviathanScene?)=scene!=null && (
        scene.riposte>0 || scene.recovery>0 || scene.evading ||
        scene.patrol(0)?.hostile==true || scene.patrol(1)?.hostile==true)

    // The current TRL1 ring can change several times during a gust. Only
    // connect two real footfalls, never an aim change or the next-ring preview.
    private fun landed(road:WaterRoad,tick:Long,x:Double,y:Double,grounded:Boolean,muted:Boolean):Boolean {
        if(tick<shelfTick || tick-shelfTick>30 || muted || !road.expedition) {
            shelf=0
            climbing=false
        }
        shelfTick=tick
        if(muted || !road.expedition)return false
        if(!grounded) {
            if(shelf!=0 && y+.72<shelfFloor-.5)climbing=true
            return false
        }
        val tier=if(road.skyBellHere && road.skyBellIntact &&
            kotlin.math.abs(x-road.skyBellX-.5)<=2.5 && kotlin.math.abs(y+.72-road.skyBellFloor)<.1)
            road.skyTier else 0
        val arrival=climbing && tier==shelf+1 && road.skyBellFloor<shelfFloor
        // Consume the landing even if an earlier environmental cue wins.
        shelf=tier
        shelfFloor=road.skyBellFloor
        climbing=false
        return arrival
    }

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
        greeting=-1L
        acknowledged=false
        for(i in rooms.indices) {
            val room=rooms[i]
            if(kotlin.math.abs(x-room.center-.5)>4.0 || kotlin.math.abs(y-room.floor+.72)>2.0)continue
            gateX=room.center
            gateFloor=room.floor
            return room.takeIf { it.stage==2 && it.service in 2..3 && it.fitted==511 && it.faults==0 }
        }
        return null
    }

    // GAT1 reports one staffed counter and at most one registered home.
    // A repair, reload or missing sample cannot establish a change of owner.
    private fun counter(rooms:List<Gatehouse>):Gatehouse? {
        var home:Gatehouse?=null
        for(i in rooms.indices) {
            val r=rooms[i]
            if(r.stage!=2 || r.fitted!=511 || r.faults!=0)continue
            if(r.service==3)return r
            if(r.service==2 && r.hearthward)home=r
        }
        return home
    }

    // The visible wick in GatehousePaint.crown mirrors with the guild sign.
    private fun lamp(r:Gatehouse,x:Double,y:Double,earned:Boolean)=Cue(
        if(earned)EidolithNativeRuntime.SOUND_WAY_YOU_MADE else EidolithNativeRuntime.SOUND_BELL,
        if(earned)GlassCue.WAY_YOU_MADE else GlassCue.ARCH,if(earned).38f else .25f,
        (r.center+.5+r.hand*23.0/16-x).toFloat(),(r.floor-54.0/16-y).toFloat())

    private fun clearFirs() {
        westFir=0
        eastFir=0
    }

    // Follow the two orchard roots in the same immutable strip as canopy().
    // A positive species/root key means standing, negative means that very
    // stem was seen falling. Never infer a cut from an axe tap or a log pile.
    private fun bough(mark:HorizonMark?,trees:IntArray?,x:Double,y:Double,tick:Long,
                      scene:LeviathanScene?):Cue? {
        val west=westFir
        val east=eastFir
        clearFirs()
        if(mark==null || trees==null || trees.size !in 28..(64*28) || trees.size%28!=0 ||
            kotlin.math.abs(x-mark.x-.5)>6 || kotlin.math.abs(y-mark.y+.72)>2 ||
            lastFir>=0 && tick-lastFir<1200)return null
        var hit=0
        var lean=0
        var i=0
        while(i<trees.size) {
            val j=i
            i+=7
            val side=trees[j]-mark.x
            if(side!= -3 && side!=3 || trees[j+1]!=mark.y || trees[j+3] !in 1..20 ||
                trees[j+6] !in 0..65535)continue
            val key=(trees[j+3] shl 16) or trees[j+6]
            val prior=if(side<0)west else east
            val hp=trees[j+4]
            val pose=trees[j+5]
            val next=when(trees[j+2]) {
                2,3 -> if(hp in 1..2)key else 0
                4 -> if(hp==0 && kotlin.math.abs(prior)==key &&
                    kotlin.math.abs(pose) in 1..20) -key else 0
                5 -> {
                    if(hp==0 && prior== -key && (pose==1 || pose== -1)) {
                        hit=side
                        lean=pose
                    }
                    0
                }
                else -> 0
            }
            if(side<0)westFir=next else eastFir=next
        }
        if(hit==0 && westFir>=0 && eastFir>=0)return null
        if(busy(scene)) {
            clearFirs()
            return null
        }
        // The lodge's own arrival can be answered after one second. Leave
        // the full five seconds for unrelated scenery. Never queue a replay.
        if(hit==0 || lastVoice>=0 && tick-lastVoice<(if(lastVoice==heard[0])60 else 300))return null
        lastFir=tick
        lastVoice=tick
        val side=if(hit<0)-1 else 1
        val inward=side!=lean
        // An inward fall answers at the bridge end. An outward fall brushes
        // the canopy over the root. Both reuse short environmental contacts.
        val dx=mark.x+.5+side*(if(inward)2.5 else 3.0)-x
        val dy=mark.y-y-(if(inward)4.25 else 6.0)-(mark.variant and 3)*.25
        return if(inward)Cue(EidolithNativeRuntime.SOUND_LANDING,GlassCue.LAND,.32f,dx.toFloat(),dy.toFloat())
            else Cue(NightSound.tread(GlassCue.STEP_MOSS),GlassCue.STEP_MOSS,.29f,dx.toFloat(),dy.toFloat())
    }

    fun approach(road:WaterRoad,tick:Long,x:Double,y:Double,scene:LeviathanScene?,
                 rooms:List<Gatehouse> = emptyList(),drum:Int=0,grounded:Boolean=false):Cue? {
        if(road.session<=0 || tick<0 || !x.isFinite() || !y.isFinite()) {
            clearFirs()
            keeper=null
            homeSince=-1L
            shelf=0
            climbing=false
            return null
        }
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
            lastFir=-1L
            clearFirs()
            lastHome=-1L
            homeSince=-1L
            keeper=counter(rooms)
            gateX=Int.MIN_VALUE
            doorway(rooms,x,y) // Reopening inside is not a fresh arrival.
            shelf=0
            climbing=false
            skyHeard.fill(-1L)
        }
        // Sample ordinary arrivals at 10 Hz. A fast pick can finish in
        // four ticks. Inspect its first visible load immediately, once per
        // simulation tick, with the same voice budget and combat vetoes.
        val due=tick!=sampled && (tick-sampled>=6 || drum!=0 && (lastVoice<0 || tick-lastVoice>=300))
        val sky=shelf!=0 || road.skyTier!=0
        if(!due && !sky)return null
        val wild=road.wild
        val roots=road.roots
        val danger=wild==null || wild[0]!=0x574c4431 || wild[14]!=0 || wild[26]==90 ||
            wild[5] in 8..9 || roots==null || roots.dead || roots.guarding>0
        val arrived=sky && landed(road,tick,x,y,grounded,danger || busy(scene))
        if(tick==sampled || !due && !arrived)return null
        if(tick-sampled>18 || danger)clearFirs()
        if(tick-sampled>30) {
            keeper=null
            homeSince=-1L
        }
        sampled=tick
        val cue=localCue(road,tick,x,y,scene,rooms,drum,danger)
        if(cue!=null || !arrived || lastVoice>=0 && tick-lastVoice<300)return cue
        val slot=road.skyTier-1
        val last=skyHeard[slot]
        if(last>=0 && tick-last<1200)return null
        skyHeard[slot]=tick
        lastVoice=tick
        return Cue(EidolithNativeRuntime.SOUND_BELL,GlassCue.ARCH,.22f,
            (road.skyBellX+.5-x).toFloat(),(road.skyBellFloor-2.5-y).toFloat())
    }

    private fun localCue(road:WaterRoad,tick:Long,x:Double,y:Double,scene:LeviathanScene?,
                         rooms:List<Gatehouse>,drum:Int,danger:Boolean):Cue? {
        val prior=keeper
        val room=counter(rooms)
        keeper=room
        val same=room!=null && prior!=null && room.watch==prior.watch && room.hand==prior.hand &&
            room.floor==prior.floor && room.kind==prior.kind
        val gate=doorway(rooms,x,y)?.takeIf { !it.hearthward || same && prior.hearthward }
        val surface=road.surfaceVisible(y)
        // Acknowledge the change once, after the Set home impact. Consume it
        // silently if interrupted or if the player leaves the counter.
        if(!same || acknowledged || !room.hearthward || room.service!=3 ||
            danger || !surface || kotlin.math.abs(x-room.center-.5)>1.5 ||
            kotlin.math.abs(y-room.floor+.72)>.6)homeSince=-1L
        else {
            if(prior.service==3 && !prior.hearthward)homeSince=tick
            if(homeSince>=0 && busy(scene))homeSince=-1L
        }
        if(!surface) {
            clearFirs()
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
        var grove:HorizonMark?=null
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
            if(lamp && mark.slot==0)grove=mark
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
        if(nearest!=null || gate!=null || homeSince>=0)clearFirs()
        if(homeSince>=0 && tick-homeSince>=24) {
            val timely=tick-homeSince<=42
            homeSince=-1L
            // Only this visit's own greeting can be answered within five
            // seconds. All unrelated voices retain the shared cooldown.
            if(timely && nearest==null && room!=null && (lastHome<0 || tick-lastHome>=1200) &&
                (lastVoice<0 || tick-lastVoice>=300 || lastVoice==greeting)) {
                lastVoice=tick
                lastGate=tick
                lastHome=tick
                acknowledged=true
                return lamp(room,x,y,true)
            }
        }
        if(nearest==null && gate==null)return bough(grove,road.scenery?.forest,x,y,tick,scene)
        if(lastVoice>=0 && tick-lastVoice<300 || busy(scene))return null
        if(nearest==null) {
            val door=gate ?: return null
            if(lastGate>=0 && tick-lastGate<1200)return null
            lastVoice=tick
            lastGate=tick
            if(door.hearthward)return lamp(door,x,y,false)
            greeting=tick
            return Cue(EidolithNativeRuntime.SOUND_ECHO,GlassCue.HOME_TONE,.24f,
                (door.center+.5-x).toFloat(),(door.floor-1.5-y).toFloat())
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
