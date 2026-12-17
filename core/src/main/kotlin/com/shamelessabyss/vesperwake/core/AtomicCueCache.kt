package com.shamelessabyss.vesperwake.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/** Publish generated PCM atomically, so a previous SoundPool reader never sees a partial file. */
object AtomicCueCache {
    private const val MAX_BYTES=44+Pcm22.RATE*4*2
    private val namePattern=Regex("vesper-(glass|moonwake)-v1-[A-Z][A-Z0-9_]*\\.wav")
    fun publish(directory:Path,name:String,wave:ByteArray):Path=publish(directory,name,wave) {}

    internal fun publish(directory:Path,name:String,wave:ByteArray,beforeReplace:()->Unit):Path {
        require(name.length<=80 && namePattern.matches(name))
        require(wave.size in 46..MAX_BYTES && wave.size%2==0)
        val header=ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN)
        require(header.getInt(0)==0x46464952 && header.getInt(4)==wave.size-8 &&
            header.getInt(8)==0x45564157 && header.getInt(12)==0x20746d66 && header.getInt(16)==16 &&
            header.getShort(20).toInt()==1 && header.getShort(22).toInt()==1 && header.getInt(24)==Pcm22.RATE &&
            header.getInt(28)==Pcm22.RATE*2 && header.getShort(32).toInt()==2 && header.getShort(34).toInt()==16 &&
            header.getInt(36)==0x61746164 && header.getInt(40)==wave.size-44)
        val target=directory.resolve(name)
        // Already valid, deterministic bytes need no rewrite on Activity recreation.
        if(Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS) &&
            runCatching { verified(target,wave) }.getOrDefault(false)) return target
        // The temporary is privately named and on the same filesystem as the cache entry.
        val attempt=Files.createTempFile(directory,".vesper-audio-",".part")
        try {
            FileChannel.open(attempt,StandardOpenOption.WRITE).use { output ->
                val bytes=ByteBuffer.wrap(wave)
                while(bytes.hasRemaining()) if(output.write(bytes)<=0) throw IOException("Audio cache write did not advance")
                output.force(true)
            }
            if(!verified(attempt,wave)) throw IOException("Audio cache readback mismatch")
            beforeReplace()
            // If atomic replacement is unavailable, fail without ever truncating the canonical entry.
            return Files.move(attempt,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(attempt) }
    }

    private fun verified(path:Path,expected:ByteArray):Boolean=
        FileChannel.open(path,StandardOpenOption.READ).use { input ->
            if(input.size()!=expected.size.toLong()) return@use false
            val chunk=ByteBuffer.allocate(8192)
            var offset=0
            while(offset<expected.size) {
                chunk.clear()
                val filled=input.read(chunk)
                if(filled<=0) return@use false
                chunk.flip()
                repeat(filled) { if(chunk.get()!=expected[offset++]) return@use false }
            }
            true
        }
}
