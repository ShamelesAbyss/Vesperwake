// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.abs

/** Native sound IDs 18–27 and 128–167 match runtime_v2.rs. Never send a new command or
 * speculate on equipment. Dispatch only after an existing positive receipt. */
internal object NightSound {
    private const val MOSS=18
    private const val EARTH=19
    private const val STONE=20
    private const val SWING=21
    private const val BOW=22
    private const val PARRY=23
    const val CALL=24
    private const val PACK=25
    private const val AXE=26
    private const val HIT=27
    /** QUIET selects the PRISMA day/cave bed. Named cues use the gain
     * authored for RESONANCE, independent of the fallback sample mix. */
    data class Score(val id:Int,val gain:Int)
    fun score(day:Double,weather:Weather,cave:Boolean,biome:Biome,cue:Moonwake):Score {
        val stream=AudioEnvironment.from(day,weather,cave,cue,biome).musicStream ?: return Score(0,0)
        val id=when {
            cue==Moonwake.CLEAR_NIGHT || cue==Moonwake.VITRIAL_HUSH -> 4
            cue==Moonwake.UNDER_STONE || (cue==Moonwake.QUIET && cave) -> 3
            biome==Biome.LANTERNFEN -> 1
            else -> 2
        }
        val gain=if(cue==Moonwake.QUIET)stream.gain else cue.gain
        return Score(id,(gain*100f).toInt().coerceIn(0,100))
    }

    fun tread(cue:GlassCue)=when(cue) {
        GlassCue.STEP_MOSS -> MOSS
        GlassCue.STEP_EARTH -> EARTH
        GlassCue.STEP_STONE -> STONE
        else -> EidolithNativeRuntime.SOUND_FOOTSTEP
    }
    fun accepted(verb:Int,worn:Int):Int?=when(verb) {
        99 -> EidolithNativeRuntime.SOUND_BELL
        86,87 -> PARRY
        88 -> if(worn and ((1 shl 1) or (1 shl 22) or (1 shl 25))!=0 &&
            worn and ((1 shl 2) or (1 shl 3) or (1 shl 4))!=0) BOW else SWING
        124,131 -> AXE
        Sporelight.TEND -> MOSS
        125,in 132..135,161,162,163,164,165,166,167,170,172,174,175,176,213,214,266 -> PACK
        97,98,155,156,157,158,171,173,265 -> EidolithNativeRuntime.SOUND_CRAFT
        144,145,149 -> EidolithNativeRuntime.SOUND_MINING_IMPACT
        else -> null
    }

    fun launch(kind:Int):Int?=when(kind) {
        1->AXE
        2->SWING
        in 3..5->BOW
        6,8->EidolithNativeRuntime.SOUND_BELL
        7->MOSS
        9->STONE
        10->SWING
        11->PARRY
        else->null
    }

    /** WLD1 uses sixteenths for actors. Subscribe to present animals only. */
    class Listener {
        private var lastSession=0L
        private var last=Long.MIN_VALUE
        private var lastCut=Long.MIN_VALUE
        private var lastLip=Long.MIN_VALUE
        fun observe(sid:Long,tick:Long,x:Double,y:Double,before:IntArray?,now:IntArray?,
                    bird:Nightjar?=null,previousBird:Nightjar?=null):Voice? {
            if(sid<=0 || tick<0 || now==null || now.size!=28 || now[0]!=0x574c4431) return null
            if(sid!=lastSession || tick<last || tick<lastCut || tick<lastLip) {
                lastLip=tick
                lastCut=tick
                lastSession=sid
                last=tick
                return null
            }
            if(now[14]!=0 || now[26]==90) {
                if(now[14] in 1..5 && before!=null && before.size==28 && before[0]==now[0] &&
                    before[14] in 1..5 && before[11]==now[11]){
                    if(before[16]>now[16])return Voice(HIT,8,.70f,0f,0f)
                    val defense=now[5] ushr 24 and 7
                    if((before[5] ushr 24 and 7)!=defense && (defense==1 || defense==4))
                        return Voice(PARRY,9,if(defense==1).87f else .54f,0f,0f)
                    if(before[12]>now[12]){
                        val critical=now[5] and 32!=0
                        val sound=if(now[5] and (1 shl 23)!=0)EidolithNativeRuntime.SOUND_ECHO else HIT
                        return Voice(sound,7,if(critical).83f else .53f,
                            (now[2]/16.0-x).toFloat(),(now[3]/16.0-y).toFloat())
                    }
                }
                return null
            }
            if(tick-lastCut>=18L)bird?.interruption(x,y)?.let {
                lastCut=tick
                return it
            }
            // One quiet bell from the safe side when the gold arrow
            // appears. No guessed height, delayed cue or redraw replay.
            if(tick-lastLip>=30L && bird!=null && bird.ledge!=0 &&
                previousBird?.action==2 && previousBird.ledge==0) {
                lastLip=tick
                return Voice(EidolithNativeRuntime.SOUND_BELL,3,.32f,bird.ledge*2f,-.5f)
            }
            if(tick-last<480L)return null
            bird?.call(previousBird,x,y)?.let { last=tick; return it }
            if(now[1] !in 1..43) return null
            val dx=now[2]/16.0-x
            val dy=now[3]/16.0-y
            if(!dx.isFinite() || !dy.isFinite() || abs(dx)>9 || abs(dy)>4) return null
            last=tick
            return Voice(CALL,2,.32f,dx.toFloat(),dy.toFloat(),now[1])
        }
    }
    data class Voice(val id:Int,val priority:Int,val gain:Float,val dx:Float,val dy:Float,val species:Int=0) {
        // Keep landmark and GlassSound fallback calls on their original IDs.
        val nativeId get()=if(id==CALL && species in 4..43) 128+(species-4) else id
    }
}
