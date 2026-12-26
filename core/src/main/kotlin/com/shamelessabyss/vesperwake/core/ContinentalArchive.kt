// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** An export receipt, never a PortableWorldSave.Verified or an import source.
 * Only one selected primary is decoded. No backup, staged save or new world
 * can substitute for it between the preview and the player's confirmation. */
class ContinentalArchive private constructor(
    val source:WorldSlot, val id:UUID, val seed:Long, val profile:Int, val size:Int,
    val ticks:Long, val saveBytes:Int, val sha256:String
) {
    companion object {
        // Stored entries, fixed paths and bounded metadata made only of numbers and a UUID.
        const val MAX_BYTES=ContinentalSlotSave.MAX_BYTES+4096

        private fun verified(directory:SlotDirectory,source:WorldSlot,id:UUID,seed:Long,
                             authorize:(ByteArray,UUID)->Boolean):Pair<ContinentalArchive,ByteArray>? {
            if(source==WorldSlot.LEGACY)return null
            val files=directory.files(source)
            if(!files.primary.exists || files.backup.exists || files.uncommitted)return null
            val raw=files.primary.bytes ?: return null
            if(!ContinentalSlotSave.matches(raw))return null
            val world=runCatching { Sandbox.decodeNativeSlotMirror(raw) }.getOrNull() ?: return null
            val header=ByteBuffer.wrap(raw)
            if(world.seed!=seed || UUID(header.getLong(8),header.getLong(16))!=id)return null
            if(!authorize(raw,id))return null
            val digest=MessageDigest.getInstance("SHA-256").digest(raw)
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }
            return ContinentalArchive(source,id,seed,ContinentalSlotSave.verifiedProfile(raw),
                header.get(32).toInt(),world.clockTicks,raw.size,digest) to raw
        }

        fun review(directory:SlotDirectory,source:WorldSlot,id:UUID,seed:Long,
                   authorize:(ByteArray,UUID)->Boolean):ContinentalArchive? =
            verified(directory,source,id,seed,authorize)?.first

        /** Compare to our own immutable output, never parse a provider-supplied ZIP. */
        fun matches(stream:InputStream,expected:ByteArray,stopped:()->Boolean={false}):Boolean {
            require(expected.size in 1..MAX_BYTES)
            fun checkpoint() {
                if(stopped() || Thread.currentThread().isInterrupted)throw CancellationException()
            }
            val buffer=ByteArray(8192)
            var at=0
            while(at<expected.size) {
                checkpoint()
                val limit=minOf(buffer.size,expected.size-at)
                val n=stream.read(buffer,0,limit)
                if(n !in 1..limit)return false
                for(i in 0 until n)if(buffer[i]!=expected[at+i])return false
                at+=n
            }
            checkpoint()
            return stream.read()==-1
        }
    }

    /** Recheck on WorldLane and freeze before Android pauses play for its picker. */
    fun document(directory:SlotDirectory,authorize:(ByteArray,UUID)->Boolean):ByteArray? {
        val (latest,raw)=verified(directory,source,id,seed,authorize) ?: return null
        if(latest.sha256!=sha256)return null
        val summary="""Vesperwake Continental archive

This archive preserves one committed expedition for offline safekeeping.
It cannot be imported into a playable slot. It contains no separate Hero roster.
Keep these files together. SHA256SUMS covers the original save.

World ID  $id
Seed  $seed
Terrain profile  $profile
Size index  $size
World ticks  $ticks
Save bytes  $saveBytes
"""
        val result=ByteArrayOutputStream(raw.size+1024)
        ZipOutputStream(result).use { zip ->
            fun add(path:String,bytes:ByteArray) {
                val entry=ZipEntry(path).apply {
                    method=ZipEntry.STORED
                    size=bytes.size.toLong()
                    compressedSize=bytes.size.toLong()
                    crc=CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
            add("expedition.vpc1",raw)
            add("SHA256SUMS","$sha256  expedition.vpc1\n".toByteArray())
            add("Expedition.txt",summary.toByteArray())
        }
        check(result.size()<=MAX_BYTES)
        return result.toByteArray()
    }
}
