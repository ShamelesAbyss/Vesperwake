package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs

fun checkMoonwake() {
    check(Moonwake.from(Double.NaN,Weather.RAIN)==Moonwake.QUIET)
    check(Moonwake.from(.3,Weather.CLEAR)==Moonwake.QUIET)
    check(Moonwake.from(0.0,Weather.CLEAR)==Moonwake.FIRST_COLOR)
    check(Moonwake.from(.139,Weather.CLEAR)==Moonwake.FIRST_COLOR)
    check(Moonwake.from(.14,Weather.CLEAR)==Moonwake.QUIET)
    check(Moonwake.from(.08,Weather.RAIN)==Moonwake.RAIN)
    check(Moonwake.from(.55,Weather.CLEAR)==Moonwake.CLEAR_NIGHT)
    check(Moonwake.from(.93,Weather.CLEAR)==Moonwake.QUIET)
    check(Moonwake.from(.75,Weather.RAIN)==Moonwake.RAIN)
    check(Moonwake.from(.75,Weather.RAIN,true)==Moonwake.UNDER_STONE)
    check(Moonwake.from(.08,Weather.RAIN,true)==Moonwake.UNDER_STONE)
    check(Moonwake.from(.75,Weather.CLEAR,true)==Moonwake.CLEAR_NIGHT)
    check(runCatching { MoonwakeSynthesis.encode(Moonwake.QUIET) }.isFailure)
    val hashes = mutableSetOf<String>()
    for(cue in Moonwake.entries.filter { it!=Moonwake.QUIET }) {
        val a=MoonwakeSynthesis.encode(cue)
        check(a.contentEquals(MoonwakeSynthesis.encode(cue)))
        val b=ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN)
        check(a.size==176444 && b.getInt(24)==22050 && b.getInt(40)==176400)
        var peak=0; var total=0L
        for(i in 44 until a.size step 2) {
            val v=b.getShort(i).toInt()
            peak=maxOf(peak,abs(v))
            total+=v
        }
        val first=b.getShort(44).toInt(); val second=b.getShort(46).toInt()
        val last=b.getShort(a.size-2).toInt()
        check(peak in 1000..6500 && cue.gain<=.26f)
        check(abs(total.toDouble()/MoonwakeSynthesis.FRAMES)<1)
        check(abs(first-last)<220 && abs((second-first)-(first-last))<8)
        check(abs(MoonwakeSynthesis.signal(cue,0.0)-MoonwakeSynthesis.signal(cue,4.0))<1e-10)
        val digest=MessageDigest.getInstance("SHA-256").digest(a).joinToString("") { "%02x".format(it.toInt() and 255) }
        check(hashes.add(digest))
        val pcm=MessageDigest.getInstance("SHA-256").digest(a.copyOfRange(44,a.size))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        println("Moonwake ${cue.name}: peak=$peak, WAV SHA-256 $digest; PCM payload SHA-256 $pcm")
    }
}
