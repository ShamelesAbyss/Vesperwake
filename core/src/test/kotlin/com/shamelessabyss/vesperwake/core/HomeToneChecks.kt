package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs

fun checkHomeTone() {
    val tone=ChimeSynthesis.encode(GlassCue.HOME_TONE)
    val lamp=ChimeSynthesis.encode(GlassCue.LAMP_SETTLE)
    val frames=GlassCue.HOME_TONE.frames
    check(frames==9702 && tone.size==44+frames*2)
    check(tone.contentEquals(ChimeSynthesis.encode(GlassCue.HOME_TONE)) && !tone.contentEquals(lamp))
    val pcm=ByteBuffer.wrap(tone).order(ByteOrder.LITTLE_ENDIAN)
    fun sample(i:Int)=pcm.getShort(44+i*2).toInt()
    check(pcm.getInt(24)==22050)
    check((0..300).all { sample(it)==0 } && (frames-24 until frames).all { sample(it)==0 })
    val peak=(0 until frames).maxOf { abs(sample(it)) }
    val lampBuffer=ByteBuffer.wrap(lamp).order(ByteOrder.LITTLE_ENDIAN)
    val lampPeak=(0 until GlassCue.LAMP_SETTLE.frames).maxOf { abs(lampBuffer.getShort(44+it*2).toInt()) }
    check(peak in 2400..2600 && peak<lampPeak)
    fun energy(a:Int,b:Int)=(a until b).map { sample(it).toDouble()*sample(it) }.average()
    check(energy(1200,1500)>energy(8800,9400)*3 && energy(4600,5800)>energy(8800,9400)*3)
    check(ChimeSynthesis.focusHoldMillis(GlassCue.HOME_TONE,1f)==465L)
    // PRISMA adds longer creature/defeat cues; focus must cover their real PCM too.
    for(cue in GlassCue.entries) {
        val expected=maxOf(400L,kotlin.math.ceil(cue.frames*1000.0/ChimeSynthesis.RATE).toLong()+25L)
        check(ChimeSynthesis.focusHoldMillis(cue,1f)==expected)
    }
    check(listOf(GlassCue.STONE,GlassCue.LUMEN,GlassCue.PLACE,GlassCue.ECHO,GlassCue.ARCH,
        GlassCue.CRAFT,GlassCue.LAMP_SETTLE,GlassCue.WAY_YOU_MADE).all { ChimeSynthesis.focusHoldMillis(it,1f)==400L })
    val sha=MessageDigest.getInstance("SHA-256").digest(tone).joinToString("") { "%02x".format(it) }
    check(sha=="64af070954f73a7fbe0422c3b1eb5c31831e96fc8155efdf82f6b967573e1ec0") { sha }
    println("Home Tone: $frames frames, peak=$peak < lamp $lampPeak, WAV SHA256 $sha")
}
