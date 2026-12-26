package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

fun checkAudio() {
    // First frame on the cold API 34 emulator, then a slow seek and recovery.
    check(CinematicStart.next(-1, 0, 0, 0) == CinematicStart.WAIT)
    check(CinematicStart.next(700, 257, 0, 0) == 700)
    check(CinematicStart.next(1100, 700, 1, 400) == 1280)
    check(CinematicStart.next(1240, 1280, 2, 140) == CinematicStart.OPEN)
    check(CinematicStart.next(8800, 9250, 1, 250) == 8800)
    check(CinematicStart.next(9890, 9120, 3, 100) == CinematicStart.STOP)
    check(CinematicStart.next(9890, 9750, 3, 100) == CinematicStart.OPEN)
    checkEffectWarmup()
    checkAtomicCueCache()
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
    val arch=ChimeSynthesis.encode(GlassCue.ARCH)
    check(arch.size==15920)
    val oracle=java.security.MessageDigest.getInstance("SHA-256").digest(arch).joinToString("") { "%02x".format(it) }
    check(oracle=="a9bdac135826ef50e733443f2c0256a8423765f5b7ce449cf1b39c1ab99bd7d8")
    println("Glass Dusk cues: ${GlassCue.entries.size} distinct deterministic WAVs, bounded peaks and zero endpoints")
}


