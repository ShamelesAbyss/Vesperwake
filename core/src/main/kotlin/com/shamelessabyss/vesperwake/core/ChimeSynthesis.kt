package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

// Append only: the first five ordinals and PCM are compatibility contracts.
enum class GlassCue(val frames:Int) {
    STONE(3528), LUMEN(7497), PLACE(4410), ECHO(6615), ARCH(7938),
    EARTH(3087), MOSS(3307), STEP(2425), JUMP(5292), LAND(4851), CRAFT(7938),
    UI(2425), UI_BACK(3087), CREATURE(11025), ATTACK(3528), HIT(5733), GUARD(6174), DEFEAT(15435),
    LAMP_SETTLE(7056), HOME_TONE(9702), WAY_YOU_MADE(7938),
    STEP_MOSS(2425), STEP_EARTH(2425), STEP_STONE(2425)
}

/** Original, deterministic 22.05 kHz mono PCM. No sample or codec dependency. */
object ChimeSynthesis {
    const val RATE=22_050

    /** Keep the existing transient focus window, extending it only for a longer cue. */
    fun focusHoldMillis(cue:GlassCue,playbackRate:Float):Long {
        require(playbackRate.isFinite() && playbackRate in .5f..2f)
        val duration=kotlin.math.ceil(cue.frames*1000.0/(RATE*playbackRate.toDouble())).toLong()
        return maxOf(400L,duration+25L)
    }
    /** Only a successful material placement can request a one-shot. */
    fun placementCue(material:Tile,result:PlacementResult,lumen:LumenOrigin?=null):GlassCue? {
        if(result!==PlacementResult.Placed) return null
        return when(material) {
            Tile.LUMEN->if(lumen==LumenOrigin.INSTALLED_LAMP) GlassCue.LAMP_SETTLE else GlassCue.PLACE
            Tile.EARTH,Tile.MOSS,Tile.STONE->GlassCue.PLACE
            Tile.AIR,Tile.BEDROCK->null
        }
    }
    private fun wave(t:Double,hz:Double,decay:Double)=
        StrictMath.sin(2.0*StrictMath.PI*hz*t)*StrictMath.exp(-decay*t)
    fun encode(cue:GlassCue):ByteArray {
        val count=cue.frames
        return Pcm22.encode(count) { i ->
            val t=i.toDouble()/RATE
            val e=minOf(1.0,i/100.0,(count-1-i)/220.0)
            val sound=when(cue) {
                GlassCue.STONE -> .38*wave(t,118.0,46.0)+.18*wave(t,417.0,94.0)+.10*wave(t,761.0,105.0)
                GlassCue.LUMEN -> .23*wave(t,523.25,10.0)+.13*wave(t,783.99,17.0)+.09*wave(t,1046.50,23.0)
                GlassCue.PLACE -> .31*wave(t,174.0,32.0)+.14*wave(t,261.0,54.0)+.07*wave(t,367.0,72.0)
                GlassCue.ARCH -> {
                    // A low stone resonator followed by two quieter wall reflections.
                    fun reflected(delay:Double,hz:Double,decay:Double):Double {
                        val age=t-delay
                        return if(age<=0.0) 0.0 else minOf(1.0,age/.006)*wave(age,hz,decay)
                    }
                    .18*wave(t,211.0,12.0)+.095*wave(t,457.0,21.0)+.045*wave(t,732.0,53.0)+
                        .11*reflected(.071,316.5,19.0)+.055*reflected(.139,477.0,31.0)
                }
                GlassCue.CRAFT -> {
                    // Peened stone under an emerging 3:2 and 5:4 pair; a small one-shot, not a tune.
                    fun bloom(delay:Double,hz:Double,decay:Double,attack:Double):Double {
                        val age=t-delay
                        if(age<=0.0) return 0.0
                        val rise=minOf(1.0,age/attack)
                        return rise*rise*wave(age,hz,decay)
                    }
                    val tap=.13*wave(t,143.0,48.0)+.062*wave(t,659.0,91.0)
                    val warmed=.14*bloom(.032,196.0,11.0,.040)+.088*bloom(.046,294.0,14.0,.049)+
                        .055*bloom(.059,245.0,12.0,.052)+.022*bloom(.076,392.0,18.0,.051)
                    val seam=if(i<24 || i>=count-24) 0.0 else minOf(1.0,(i-24)/140.0,(count-25-i)/360.0)
                    seam*(tap+warmed)
                }
                GlassCue.LAMP_SETTLE -> {
                    fun light(delay:Double,hz:Double,decay:Double,attack:Double):Double {
                        val age=t-delay
                        if(age<=0.0) return 0.0
                        val rise=minOf(1.0,age/attack)
                        return rise*rise*wave(age,hz,decay)
                    }
                    val tap=.082*wave(t,184.0,48.0)+.041*wave(t,459.0,82.0)
                    val chamber=.119*light(.039,261.625,12.0,.041)+.057*light(.064,391.995,16.0,.049)+
                        .034*light(.081,130.8125,10.0,.053)
                    val seam=if(i<24 || i>=count-24) 0.0 else minOf(1.0,(i-24)/125.0,(count-25-i)/420.0)
                    seam*(tap+chamber)
                }
                GlassCue.HOME_TONE -> {
                    fun bell(delay:Double,hz:Double,decay:Double,attack:Double):Double {
                        val age=t-delay
                        if(age<=0.0) return 0.0
                        val rise=minOf(1.0,age/attack)
                        return rise*rise*wave(age,hz,decay)
                    }
                    val pair=.079*bell(.015,439.5,17.0,.018)+.068*bell(.098,329.625,13.0,.021)
                    val hearth=.071*bell(.161,219.75,7.4,.036)+.023*bell(.161,109.875,6.9,.043)
                    val seam=if(i<24 || i>=count-24) 0.0 else minOf(1.0,(i-24)/140.0,(count-25-i)/470.0)
                    seam*(pair+hearth)
                }
                GlassCue.WAY_YOU_MADE -> {
                    // Two quiet stone landings leading into a settled low/upper pair.
                    fun tread(delay:Double,hz:Double,decay:Double,rise:Double):Double {
                        val age=t-delay
                        if(age<=0.0) return 0.0
                        val attack=minOf(1.0,age/rise)
                        return attack*attack*wave(age,hz,decay)
                    }
                    val first=.09*tread(.008,196.0,28.0,.012)+.045*tread(.008,587.25,45.0,.008)
                    val second=.077*tread(.106,246.75,23.0,.014)+.027*tread(.106,740.25,42.0,.009)
                    val settled=.077*tread(.173,293.75,12.0,.029)+.035*tread(.173,146.875,13.0,.031)
                    val seam=if(i<24 || i>=count-24) 0.0 else minOf(1.0,(i-24)/110.0,(count-25-i)/350.0)
                    seam*(first+second+settled)
                }
                GlassCue.ECHO -> .22*wave(t,293.66,12.0)+.11*wave(t,587.33,18.0)+.05*wave(t,880.0,25.0)
                GlassCue.EARTH -> .27*wave(t,87.0,37.0)+.12*wave(t,193.0,65.0)+.08*grain(i)*StrictMath.exp(-55*t)
                GlassCue.MOSS -> .14*wave(t,146.0,44.0)+.17*grain(i+73)*StrictMath.exp(-38*t)
                GlassCue.STEP -> .19*wave(t,96.0,48.0)+.08*grain(i+151)*StrictMath.exp(-70*t)
                // Original treads: damped friction/grit and low body, not pitched mining chimes.
                GlassCue.STEP_MOSS -> .18*(grain(i+1901)+grain(i+1900))*.5*StrictMath.exp(-43*t)+
                    .065*wave(t,63.0,74.0)
                GlassCue.STEP_EARTH -> .19*grain(i+2903)*StrictMath.exp(-58*t)+
                    .075*(grain(i/5+3907))*StrictMath.exp(-39*t)+.09*wave(t,79.0,65.0)
                GlassCue.STEP_STONE -> .22*(grain(i+4909)-.35*grain(i+4908))*StrictMath.exp(-91*t)+
                    .12*wave(t,112.0,57.0)+.035*wave(t,187.0,103.0)
                GlassCue.JUMP -> .20*wave(t,180.0+500*t,18.0)+.075*wave(t,350.0+700*t,24.0)
                GlassCue.LAND -> .29*wave(t,72.0,29.0)+.13*wave(t,142.0,44.0)+.06*grain(i+211)*StrictMath.exp(-52*t)
                GlassCue.UI -> .19*wave(t,698.46,40.0)+.07*wave(t,1047.69,54.0)
                GlassCue.UI_BACK -> .17*wave(t,440.0,30.0)+.07*wave(t,293.66,43.0)
                GlassCue.CREATURE -> .15*wave(t,230.0+32*StrictMath.sin(37*t),9.0)+.06*wave(t,462.0,12.0)
                GlassCue.ATTACK -> .12*wave(t,480.0-750*t,31.0)+.15*grain(i+397)*StrictMath.exp(-38*t)
                GlassCue.HIT -> .27*wave(t,105.0,23.0)+.10*wave(t,263.0,38.0)+.06*grain(i+601)*StrictMath.exp(-45*t)
                GlassCue.GUARD -> .21*wave(t,311.13,18.0)+.11*wave(t,466.70,29.0)+.055*wave(t,933.4,47.0)
                GlassCue.DEFEAT -> .16*wave(t,196.0,7.0)+.10*delayed(t,.17,146.83,9.0)+.07*delayed(t,.34,98.0,12.0)
            }
            32767*e*sound
        }
    }

    private fun delayed(t:Double,delay:Double,hz:Double,decay:Double):Double {
        val age=t-delay
        return if(age<=0.0) 0.0 else minOf(1.0,age/.006)*wave(age,hz,decay)
    }

    /** Integer hash noise, deterministic across platforms; no recordings. */
    private fun grain(index:Int):Double {
        var n=index*374761393+668265263
        n=(n xor (n ushr 13))*1274126177
        n=n xor (n ushr 16)
        return (n and 0xffff)/32767.5-1.0
    }
}

internal object Pcm22 {
    const val RATE=22_050
    fun encode(count:Int,scaledSample:(Int)->Double):ByteArray {
        // Long-form loops are decoded by MediaPlayer, never loaded into SoundPool.
        require(count in 1..RATE*32)
        val data=ByteArray(44+count*2)
        val b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(s:String) { for(c in s) b.put(c.code.toByte()) }
        tag("RIFF"); b.putInt(data.size-8); tag("WAVE")
        tag("fmt "); b.putInt(16); b.putShort(1); b.putShort(1); b.putInt(RATE)
        b.putInt(RATE*2); b.putShort(2); b.putShort(16); tag("data"); b.putInt(count*2)
        for(i in 0 until count)
            b.putShort(scaledSample(i).roundToInt().coerceIn(-32768,32767).toShort())
        return data
    }
}
