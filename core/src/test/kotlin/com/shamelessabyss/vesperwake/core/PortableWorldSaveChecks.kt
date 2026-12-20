package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.CRC32
import kotlin.math.floor

fun checkPortableWorldSave() {
    val g=Sandbox.begin(-19)
    val x=floor(g.x).toInt()
    check(g.workMine(x,g.groundDatum(x))==MineResult.MINED)
    repeat(137){g.tick()}
    val current=g.encode()
    fun stamp(bytes:ByteArray){
        ByteBuffer.wrap(bytes).putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    }
    fun fails(block:()->Unit)=check(runCatching(block).exceptionOrNull() is IllegalArgumentException)
    for(version in 1..3) {
        val payload=current.copyOf(current.size-when(version){1->9;2->1;else->0})
        ByteBuffer.wrap(payload).putInt(4,version); stamp(payload)
        val before=payload.copyOf()
        val wrapped=PortableWorldSave.encode(payload)
        check(wrapped.size==before.size+PortableWorldSave.HEADER_BYTES)
        check(PortableWorldSave.encode(before).contentEquals(wrapped))
        payload.fill(0)
        val decoded=PortableWorldSave.decode(wrapped)
        check(decoded.seed==-19L && decoded.saveVersion==version)
        check(decoded.originalBytes().contentEquals(before))
        check(Sandbox.decode(decoded.originalBytes()).clockTicks==if(version==1)0L else 137L)
        decoded.originalBytes().fill(0); wrapped.fill(0)
        check(decoded.originalBytes().contentEquals(before))
    }
    val valid=PortableWorldSave.encode(current)
    for(i in listOf(0,4,5,9,PortableWorldSave.HEADER_BYTES,valid.lastIndex)){
        val corrupt=valid.copyOf(); corrupt[i]=(corrupt[i].toInt() xor 1).toByte()
        fails { PortableWorldSave.decode(corrupt) }
    }
    fails { PortableWorldSave.decode(valid.copyOf(valid.size-1)) }
    fails { PortableWorldSave.decode(valid.copyOf(valid.size+1)) }
    fails { PortableWorldSave.decode(ByteArray(PortableWorldSave.MAX_ENVELOPE_BYTES+1)) }
    fails { PortableWorldSave.decode(valid.copyOf().also{ByteBuffer.wrap(it).putInt(5,Int.MAX_VALUE)}) }
    fails { PortableWorldSave.encode(ByteArray(Sandbox.MAX_SAVE_LENGTH+1)) }
    fails { PortableWorldSave.encode(current.copyOf(64)) }
    val malformed=current.copyOf().also{ByteBuffer.wrap(it).putInt(4,4); stamp(it)}
    fails { PortableWorldSave.encode(malformed) }
    val rehashed=valid.copyOf()
    malformed.copyInto(rehashed,PortableWorldSave.HEADER_BYTES)
    MessageDigest.getInstance("SHA-256").digest(malformed).copyInto(rehashed,9)
    fails { PortableWorldSave.decode(rehashed) }
    val maximum=ByteArray(Sandbox.MAX_SAVE_LENGTH)
    val blank=Sandbox.begin(8).encode()
    val buffer=ByteBuffer.wrap(maximum).put(blank,0,57).putInt(Sandbox.MAX_EDITS)
    repeat(Sandbox.MAX_EDITS){i->buffer.putInt(1000+i).putInt(-80).put(Tile.STONE.ordinal.toByte())}
    buffer.put(blank,61,9).putInt(4,5).putInt(0).putInt(6).putLong(0L)
        .put(2.toByte()).put(1.toByte()).putInt(2).putInt(1).putInt(0)
    stamp(maximum)
    val invalid=maximum.copyOf()
    ByteBuffer.wrap(invalid).putInt(invalid.size-34,256) // Seal without vault or crown prerequisites.
    stamp(invalid)
    fails { PortableWorldSave.encode(invalid) }
    val invalidLp=maximum.copyOf()
    invalidLp[invalidLp.size-18]=7 // Out-of-range geometry preset.
    stamp(invalidLp)
    fails { PortableWorldSave.encode(invalidLp) }
    val maxWrapped=PortableWorldSave.encode(maximum)
    check(maxWrapped.size==PortableWorldSave.MAX_ENVELOPE_BYTES)
    check(PortableWorldSave.decode(maxWrapped).originalBytes().contentEquals(maximum))
    println("Portable world save: v1-v5 exact bytes, maximum ${maxWrapped.size}, strict length, corruption, valid hash with invalid payload refused")
}
