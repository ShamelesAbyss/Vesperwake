package com.shamelessabyss.vesperwake.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException

internal fun checkPortableWorldSaveInput() {
    val exact=Sandbox.begin(-19L).encode()
    val envelope=PortableWorldSave.encode(exact)
    class Source(private val bytes:ByteArray,private val zero:Boolean=false):InputStream() {
        var pos=0
        var reads=0
        var singles=0
        var closed=false
        override fun available():Int=error("Should not trust size hints")
        override fun read():Int {
            singles++
            return if(pos==bytes.size) -1 else bytes[pos++].toInt() and 255
        }
        override fun read(b:ByteArray,off:Int,len:Int):Int {
            reads++
            if(pos==bytes.size) return -1
            if(zero && reads%2==1) return 0
            val count=minOf(len,bytes.size-pos,3)
            bytes.copyInto(b,off,pos,pos+count)
            pos+=count
            return count
        }
        override fun close() { closed=true }
    }
    fun rejected(bytes:ByteArray) {
        check(runCatching { PortableWorldSaveInput.read(Source(bytes,true)) }.exceptionOrNull() is IllegalArgumentException)
    }
    val fragmented=Source(envelope,true)
    val result=PortableWorldSaveInput.read(fragmented)
    check(result.seed==-19L && result.originalBytes().contentEquals(exact) &&
        fragmented.singles>0 && !fragmented.closed)
    result.originalBytes().fill(0); envelope.fill(0)
    check(result.originalBytes().contentEquals(exact))
    val correct=PortableWorldSave.encode(exact)
    rejected(byteArrayOf())
    rejected(correct.copyOf(correct.size-1))
    rejected(correct.copyOf().apply { this[lastIndex]=(this[lastIndex].toInt() xor 1).toByte() })
    rejected(correct+byteArrayOf(0))
    val max=PortableWorldSave.MAX_ENVELOPE_BYTES
    val long=Source(ByteArray(max+9))
    val oversized=runCatching { PortableWorldSaveInput.read(long) }.exceptionOrNull()
    check(oversized is IllegalArgumentException && oversized.message=="Portable world document is too large" &&
        long.pos==max+1 && !long.closed)
    val cap=Source(ByteArray(max))
    val exactlyBound=runCatching { PortableWorldSaveInput.read(cap) }.exceptionOrNull()
    check(exactlyBound is IllegalArgumentException && exactlyBound.message!="Portable world document is too large" && cap.pos==max)
    val empty=Source(correct,true)
    check(runCatching { PortableWorldSaveInput.read(empty){true} }.exceptionOrNull() is CancellationException)
    check(empty.reads==0)
    val partial=Source(correct,true)
    check(runCatching { PortableWorldSaveInput.read(partial){partial.pos>=4} }.exceptionOrNull() is CancellationException)
    check(partial.pos in 4 until correct.size)
    Thread.currentThread().interrupt()
    try {
        check(runCatching { PortableWorldSaveInput.read(empty) }.exceptionOrNull() is CancellationException)
        check(Thread.currentThread().isInterrupted && empty.reads==0)
    } finally { Thread.interrupted() }
    val broken=object:InputStream() {
        override fun read():Int=throw IOException("provider stopped")
        override fun read(b:ByteArray,off:Int,len:Int)=0
    }
    check(runCatching { PortableWorldSaveInput.read(broken) }.exceptionOrNull()?.message=="provider stopped")
    check(PortableWorldSaveInput.read(ByteArrayInputStream(correct)).originalBytes().contentEquals(exact))
    println("PORTABLE_WORLD_SAVE_INPUT_HOST_PASS; fragmented/zero reads, cap+1, exact cap, truncation, trailing bytes, checksum, cancellation, IO failure, exact immutable bytes")
}
