package com.shamelessabyss.vesperwake.core
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.sqrt

fun checkWorkshopCue() {
    val craft=ChimeSynthesis.encode(GlassCue.CRAFT)
    check(craft.contentEquals(ChimeSynthesis.encode(GlassCue.CRAFT)))
    val wav=ByteBuffer.wrap(craft).order(ByteOrder.LITTLE_ENDIAN)
    val frames=GlassCue.CRAFT.frames
    check(wav.getShort(20).toInt()==1 && wav.getShort(22).toInt()==1)
    check(wav.getInt(24)==22_050 && wav.getShort(34).toInt()==16)
    check(wav.getInt(40)==frames*2 && craft.size==44+frames*2 && frames==7938)
    fun sample(i:Int)=wav.getShort(44+2*i).toInt()
    check((0..23).all { sample(it)==0 } && (frames-24 until frames).all { sample(it)==0 })
    val peak=(0 until frames).maxOf { abs(sample(it)) }
    check(peak in 2500..9500)
    fun rms(start:Int,end:Int)=sqrt((start until end).map { sample(it).toDouble() }.sumOf { it*it }/(end-start))
    check(rms(1300,2700)>rms(700,1000)) { "The delayed warm bloom must follow the first brief stone tap." }
    for(other in listOf(GlassCue.PLACE,GlassCue.ARCH,GlassCue.STONE)) {
        val compare=ByteBuffer.wrap(ChimeSynthesis.encode(other)).order(ByteOrder.LITTLE_ENDIAN)
        val n=minOf(frames,other.frames)
        val distance=(0 until n).sumOf { abs(sample(it)-compare.getShort(44+2*it).toInt()).toLong() }.toDouble()/n
        check(distance>1000.0) { "Too close to $other (mean absolute sample difference $distance)" }
        println("distance from $other = ${"%.1f".format(java.util.Locale.ROOT,distance)} PCM units")
    }
    val sha=MessageDigest.getInstance("SHA-256").digest(craft).joinToString(""){"%02x".format(it)}
    check(sha=="41e7fa3085b9f5d899cdaf4ddccde5f4323b302ed92546961ba7d6a17f90cf36")
    println("Workshop cue PASS: frames=$frames duration=${frames/22050.0}s peak=$peak outputAfterNominalGain=${peak*.42} bytes=${craft.size} sha256=$sha")
}
