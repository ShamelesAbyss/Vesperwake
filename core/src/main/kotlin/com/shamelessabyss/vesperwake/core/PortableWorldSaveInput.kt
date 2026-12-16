package com.shamelessabyss.vesperwake.core

import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException

/** Bounded, synchronous parser for an already-open stream. Caller owns its lifetime. */
object PortableWorldSaveInput {
    fun read(stream:InputStream,cancelled:()->Boolean={false}):PortableWorldSave.Verified {
        fun checkpoint() {
            if(Thread.currentThread().isInterrupted || cancelled()) throw CancellationException()
        }
        checkpoint()
        val payload=ByteArray(PortableWorldSave.MAX_ENVELOPE_BYTES+1)
        var size=0
        while(size<payload.size) {
            checkpoint()
            val count=stream.read(payload,size,payload.size-size)
            checkpoint()
            when {
                count==-1 -> break
                count==0 -> {
                    // Some providers violate the bulk-read contract. A single-byte read
                    // either consumes one byte or proves EOF; never poll zero in a loop.
                    val next=stream.read()
                    checkpoint()
                    if(next==-1) break
                    if(next !in 0..255) throw IOException("Invalid document stream read")
                    payload[size++]=next.toByte()
                }
                count<0 || count>payload.size-size -> throw IOException("Invalid document stream read")
                else -> size+=count
            }
        }
        require(size<=PortableWorldSave.MAX_ENVELOPE_BYTES) { "Portable world document is too large" }
        checkpoint()
        val verified=PortableWorldSave.decode(payload.copyOf(size))
        checkpoint()
        return verified
    }
}
