package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs

fun checkLampSettle() {
    val cue=GlassCue.LAMP_SETTLE
    val bytes=ChimeSynthesis.encode(cue)
    check(bytes.contentEquals(ChimeSynthesis.encode(cue)))
    check(cue.frames==7056 && bytes.size==14156)
    val wav=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    check(wav.getShort(20).toInt()==1 && wav.getShort(22).toInt()==1 && wav.getInt(24)==22050 && wav.getShort(34).toInt()==16)
    check(wav.getInt(40)==14112)
    fun sample(i:Int)=wav.getShort(44+2*i).toInt()
    fun energy(r:IntRange)=r.sumOf { val s=sample(it).toLong(); s*s }.toDouble()/r.count()
    check((0 until 24).all{sample(it)==0} && (cue.frames-24 until cue.frames).all{sample(it)==0})
    check((0 until cue.frames).maxOf { abs(sample(it)) }==2604)
    check(energy(1800 until 2800)>energy(250 until 650))
    for(old in GlassCue.entries.filter{it!=cue}) {
        val oldPcm=ByteBuffer.wrap(ChimeSynthesis.encode(old)).order(ByteOrder.LITTLE_ENDIAN)
        check((0 until minOf(cue.frames,old.frames)).any{sample(it)!=oldPcm.getShort(44+2*it).toInt()})
    }
    val sha=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
    check(sha=="a20e1156e366c5cb149f340b1061b5610f1cac4a196acce797f711b754133a31")
    for(tile in Tile.entries) for(rejection in PlacementStatus.entries.filter { it!=PlacementStatus.READY })
        check(ChimeSynthesis.placementCue(tile,PlacementResult.Rejected(rejection))==null)
    for(tile in listOf(Tile.EARTH,Tile.MOSS,Tile.STONE))
        check(ChimeSynthesis.placementCue(tile,PlacementResult.Placed)==GlassCue.PLACE)
    println("Lamp settle: 7056 frames, peak 2604, PCM SHA-256 $sha; blocked placements silent")
}
