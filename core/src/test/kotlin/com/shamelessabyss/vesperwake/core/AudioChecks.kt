package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

fun checkAudio() {
    val waveforms=GlassCue.entries.map { cue ->
        val wav=ChimeSynthesis.encode(cue)
        check(wav.contentEquals(ChimeSynthesis.encode(cue)))
        check(wav.copyOfRange(0,4).decodeToString()=="RIFF" && wav.copyOfRange(8,12).decodeToString()=="WAVE")
        val b=ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        check(b.getInt(4)==wav.size-8 && b.getInt(24)==ChimeSynthesis.RATE)
        check(b.getShort(20).toInt()==1 && b.getShort(22).toInt()==1 && b.getShort(34).toInt()==16)
        check(b.getInt(40)==cue.frames*2 && wav.size==44+cue.frames*2)
        check(b.getShort(44).toInt()==0 && b.getShort(wav.size-2).toInt()==0)
        var peak=0
        for(i in 44 until wav.size step 2) peak=maxOf(peak,abs(b.getShort(i).toInt()))
        check(peak in 301..22_999)
        wav
    }
    check(waveforms.map { java.util.zip.CRC32().apply { update(it) }.value }.distinct().size==GlassCue.entries.size)
    println("Glass Dusk cues: four distinct deterministic WAVs, bounded peaks and zero endpoints")
}

