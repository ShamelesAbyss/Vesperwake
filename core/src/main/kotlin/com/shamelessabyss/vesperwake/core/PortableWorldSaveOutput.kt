package com.shamelessabyss.vesperwake.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.CancellationException

/** Write only into a verified empty seekable document already opened without truncation. */
object PortableWorldSaveOutput {
    enum class Result { WRITTEN, NONEMPTY, UNKNOWN_LENGTH }

    fun writeEmpty(channel:FileChannel,reportedSize:Long,bytes:ByteArray,cancelled:()->Boolean={false}):Result {
        require(bytes.isNotEmpty() && bytes.size<=PortableWorldSave.MAX_ENVELOPE_BYTES)
        return write(channel,reportedSize,bytes,cancelled)
    }

    fun writeArchive(channel:FileChannel,reportedSize:Long,bytes:ByteArray,cancelled:()->Boolean={false}):Result {
        require(bytes.size in 4..ContinentalArchive.MAX_BYTES && ByteBuffer.wrap(bytes).int==0x504b0304)
        return write(channel,reportedSize,bytes,cancelled)
    }

    private fun write(channel:FileChannel,reportedSize:Long,bytes:ByteArray,cancelled:()->Boolean):Result {
        fun checkRunning() {
            if(Thread.currentThread().isInterrupted || cancelled()) throw CancellationException()
        }
        checkRunning()
        if(reportedSize>0L) return Result.NONEMPTY
        if(reportedSize<0L) return Result.UNKNOWN_LENGTH
        if(channel.size()!=0L) return Result.NONEMPTY
        if(channel.position()!=0L) return Result.UNKNOWN_LENGTH
        var offset=0
        while(offset<bytes.size) {
            val batch=ByteBuffer.wrap(bytes,offset,minOf(8192,bytes.size-offset))
            while(batch.hasRemaining()) {
                checkRunning()
                val wrote=channel.write(batch)
                if(wrote<=0) throw IOException("No progress writing to document")
                offset+=wrote
            }
        }
        checkRunning()
        return Result.WRITTEN
    }
}
