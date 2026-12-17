package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

// Append only: the first five ordinals and PCM are compatibility contracts.
enum class GlassCue(val frames:Int) {
    STONE(3528), LUMEN(7497), PLACE(4410), ECHO(6615), ARCH(7938),
    EARTH(3087), MOSS(3307), STEP(2425), JUMP(5292), LAND(4851), CRAFT(8820),
    UI(2425), UI_BACK(3087), CREATURE(11025), ATTACK(3528), HIT(5733), GUARD(6174), DEFEAT(15435)
}

/** Original, deterministic 22.05 kHz mono PCM. No sample or codec dependency. */
object ChimeSynthesis {
    const val RATE=22_050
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
                GlassCue.ECHO -> .22*wave(t,293.66,12.0)+.11*wave(t,587.33,18.0)+.05*wave(t,880.0,25.0)
                GlassCue.EARTH -> .27*wave(t,87.0,37.0)+.12*wave(t,193.0,65.0)+.08*grain(i)*StrictMath.exp(-55*t)
                GlassCue.MOSS -> .14*wave(t,146.0,44.0)+.17*grain(i+73)*StrictMath.exp(-38*t)
                GlassCue.STEP -> .19*wave(t,96.0,48.0)+.08*grain(i+151)*StrictMath.exp(-70*t)
                GlassCue.JUMP -> .20*wave(t,180.0+500*t,18.0)+.075*wave(t,350.0+700*t,24.0)
                GlassCue.LAND -> .29*wave(t,72.0,29.0)+.13*wave(t,142.0,44.0)+.06*grain(i+211)*StrictMath.exp(-52*t)
                GlassCue.CRAFT -> .17*wave(t,392.0,14.0)+.12*delayed(t,.10,523.25,16.0)+.09*delayed(t,.20,659.25,18.0)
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
