package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs

fun checkWayYouMadeCue() {
    val expected=mapOf(
        GlassCue.ARCH to "a9bdac135826ef50e733443f2c0256a8423765f5b7ce449cf1b39c1ab99bd7d8",
        GlassCue.CRAFT to "41e7fa3085b9f5d899cdaf4ddccde5f4323b302ed92546961ba7d6a17f90cf36",
        GlassCue.ECHO to "7b3460ef4a60f1d1c0ce9de6387ba69ae342722c6e5a6d35a97fea819d847520",
        GlassCue.HOME_TONE to "64af070954f73a7fbe0422c3b1eb5c31831e96fc8155efdf82f6b967573e1ec0",
        GlassCue.LAMP_SETTLE to "a20e1156e366c5cb149f340b1061b5610f1cac4a196acce797f711b754133a31",
        GlassCue.LUMEN to "dcb910856249ffdbc9daf21d5d0594425e129df4754cce11a1011e66e116d068",
        GlassCue.PLACE to "810f7a14aca948f600219df865b5533662db7f2e72424c2537deb6a3b9b19ffa",
        GlassCue.STONE to "43ca14a2e9342f80ab66ec9ffc505bb18ab3fdd81de26b313c827821c93c0415",
    )
    fun hash(data:ByteArray)=MessageDigest.getInstance("SHA-256").digest(data).joinToString(""){"%02x".format(it)}
    for((prior,pin) in expected) check(hash(ChimeSynthesis.encode(prior))==pin)
    val cue=GlassCue.WAY_YOU_MADE
    val bytes=ChimeSynthesis.encode(cue)
    val view=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val sha=hash(bytes)
    check(sha=="1c919135aae461523da15e3e16dd62e50d7a71c5488d430b12888033fc5e22f9" && sha !in expected.values) { sha }
    check(cue.frames==7938 && bytes.size==15_920 && view.getInt(24)==22050 &&
        view.getShort(22).toInt()==1 && view.getShort(34).toInt()==16)
    fun sample(i:Int)=view.getShort(44+i*2).toInt()
    check((0 until 24).all { sample(it)==0 } && (cue.frames-24 until cue.frames).all{sample(it)==0})
    val peak=(0 until cue.frames).maxOf { abs(sample(it)) }
    check(peak==2485)
    fun energy(begin:Int,end:Int)=(begin until end).sumOf { i-> sample(i).toDouble()*sample(i) }/(end-begin)
    val tail=energy(7500,7900)
    check(energy(500,1100)>tail*8 && energy(2700,3300)>tail*8 && energy(4500,5200)>tail*8)
    check(ChimeSynthesis.focusHoldMillis(cue,1f)==400L)
    println("SWITCHBACK_CUE_PASS: 7938 frames, peak=$peak, prior eight cues byte-exact, SHA=$sha")
}
