package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

private fun peak(wav:ByteArray):Int {
    check(wav.size>=44 && (wav.size-44)%2==0)
    val buf=ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    check(wav.decodeToString(0,4)=="RIFF" && wav.decodeToString(36,40)=="data" && buf.getInt(40)==wav.size-44)
    var peak=0
    for(p in 44 until wav.size step 2) peak=maxOf(peak,abs(buf.getShort(p).toInt()))
    return peak
}

fun main(args:Array<String>) {
    require(args.size==1) { "Pass the exact GlassSound.kt source path." }
    val actual=Files.readString(Path.of(args[0]))
    val streams=Regex("""setMaxStreams\(([0-9]+)\)""").findAll(actual).single().groupValues[1].toInt()
    val gain=Regex("""pool\.play\(id,([.0-9]+)f,([.0-9]+)f,1,0,rate\)""").findAll(actual).single().groupValues
    check(gain[1]==gain[2] && streams in 1..8)
    val effectGain=gain[1].toDouble()
    val effects=GlassCue.entries.associateWith{peak(ChimeSynthesis.encode(it))}
    val amb=Moonwake.entries.filter { it!=Moonwake.QUIET }.associateWith{peak(MoonwakeSynthesis.encode(it))}
    val effectMax=effects.values.max() * effectGain / 32768.0
    val loopMax=amb.maxOf{(m,p)->m.gain.toDouble()*p / 32768.0}
    val bound=maxOf(streams*effectMax,(streams-1)*effectMax+loopMax)
    check(effectGain in 0.0..1.0 && amb.keys.all { it.gain in 0f..1f })
    check(bound<.85) { "Source-linear waveform budget left limited headroom: $bound" }
    println("effects=${effects.size} peaks=$effects ambient=${amb.size} peaks=$amb")
    println("streams=$streams effectGain=$effectGain loudestScaledEffect=$effectMax loudestScaledAmbient=$loopMax upperBound=$bound")
    println("AUDIO_SOURCE_MIX_BOUND_PASS: conservative source-sample sum; not Android mixing, speaker or audibility")
}
