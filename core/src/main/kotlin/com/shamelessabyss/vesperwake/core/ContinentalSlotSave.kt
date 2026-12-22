// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

/** Kotlin checks envelope structure only. Native determines all world geometry and authority. */
internal object ContinentalSlotSave {
    private const val MAGIC = 0x56504331 // VPC1
    private const val VSPR = 0x56535052
    private const val HEADER = 38
    private const val FOOTER = 4
    private const val FORMAT = 1
    private const val TERRAIN_PROFILE_MIN = 1
    private const val UNIFIED = 5
    private const val WAY_MAGIC = 0x57415931 // WAY1
    private const val WAY_BYTES = 8
    private const val VALID_WAYS = 0x1ff
    const val MAX_BYTES = HEADER + Sandbox.MAX_SAVE_LENGTH + FOOTER + 50 + 40 + 262144 + 512 + 628 + WAY_BYTES

    fun matches(bytes: ByteArray): Boolean = bytes.size >= 4 && ByteBuffer.wrap(bytes).int == MAGIC

    /** For a snapshot that passed innerSnapshot and the VSPR decoder. */
    fun verifiedProfile(bytes:ByteArray):Int = ByteBuffer.wrap(bytes).getShort(6).toInt()

    /** Count only. Rust owns which sites were actually reached. */
    fun verifiedDiscoveryCount(bytes: ByteArray): Int? =
        if (verifiedProfile(bytes) == UNIFIED)
            ByteBuffer.wrap(bytes).getInt(bytes.size - FOOTER - Int.SIZE_BYTES).countOneBits()
        else null

    /** Call only after both envelopes have independently passed structural checks. */
    fun sameVerifiedWorld(first:ByteArray, second:ByteArray):Boolean =
        (6..32).all { first[it] == second[it] }
    fun innerSnapshot(bytes: ByteArray): ByteArray {
        require(bytes.size in (HEADER + 74 + FOOTER)..MAX_BYTES)
        val b = ByteBuffer.wrap(bytes)
        require(b.int == MAGIC)
        val version = b.short.toInt()
        val profile=b.short.toInt()
        require(version in FORMAT..5 && profile in TERRAIN_PROFILE_MIN..UNIFIED)
        var idSet = false
        repeat(16) { if (b.get() != 0.toByte()) idSet = true }
        require(idSet)
        val seed = b.long
        require(b.get().toInt() in 0..6)
        val marker = b.get().toInt()
        require(when (profile) {
            3 -> marker == 'W'.code
            4 -> marker == 'C'.code
            UNIFIED -> marker == 'U'.code || marker == 'I'.code
            else -> marker == 0
        })
        val inner = b.int
        require(inner in 74..Sandbox.MAX_SAVE_LENGTH && inner<=bytes.size-HEADER-FOOTER)
        val dataEnd = bytes.size - FOOTER
        // Keep the trailer outside every existing page's length budget.
        val tail = if (profile == UNIFIED) dataEnd - WAY_BYTES else dataEnd
        if (profile == UNIFIED) {
            require(HEADER + inner <= tail && b.getInt(tail) == WAY_MAGIC)
            require(b.getInt(tail + 4) in 0..VALID_WAYS)
        }
        var page=HEADER+inner
        if(version==2 || version>=3 && page+4<=tail && b.getInt(page)==0x574c4431){
            require(page+50<=tail && b.getInt(page)==0x574c4431)
            page+=50
        }
        if(version==5){
            require(b.getShort(6).toInt()>=2 && page+44<=tail && b.getInt(page)==0x424c5431)
            val size=b.getInt(page+4)
            require(size in 44..628 && (size-44)%8==0 && size<=tail-page)
            require((0..15).all{bytes[page+8+it]==bytes[8+it]})
            require(b.getInt(page+24)==0x4b495431 && (bytes[page+28].toInt() in 0..27))
            page+=size
        }
        if(version==4 || version==5 && page+4<=tail && b.getInt(page)==0x4c455431){
            require(b.getShort(6).toInt()>=2 && page+48<=tail && b.getInt(page)==0x4c455431)
            val size=b.getInt(page+4)
            require(size in 138..512 && size<=tail-page)
            require((0..15).all{bytes[page+8+it]==bytes[8+it]})
            require(b.getInt(page+44)==0x52565231 && b.getShort(page+48).toInt()==1)
            val riverCrc=java.util.zip.CRC32().apply{update(bytes,page+44,size-48)}
            require(riverCrc.value.toInt()==b.getInt(page+size-4))
            page+=size
        }
        if(version>=3){
            require(page+40<=tail && b.getInt(page)==0x52525431)
            require((0..15).all{bytes[page+4+it]==bytes[8+it]})
            require(b.getInt(page+20) in 0..999)
            page+=28
            for(limit in intArrayOf(65536,65536,131072)){
                require(page+4<=tail)
                val size=b.getInt(page)
                require(size in 0..limit && size<=tail-page-4)
                page+=4+size
            }
        }
        require(page==tail)
        require(b.getInt(HEADER) == VSPR && b.getInt(HEADER + 4) in 3..5 && b.getLong(HEADER + 8) == seed)
        val crc = CRC32().apply { update(bytes, 0, dataEnd) }.value.toInt()
        require(b.getInt(dataEnd) == crc)
        return bytes.copyOfRange(HEADER, HEADER+inner)
    }
}
