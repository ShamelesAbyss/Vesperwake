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
    private const val FORGE_MAGIC = 0x56574631 // VWF1
    private const val FORGE_BYTES = 28
    private const val VALID_WAYS = 0x1ff
    const val MAX_BYTES = HEADER + Sandbox.MAX_SAVE_LENGTH + FOOTER + 50 + 40 + 262144 + 512 + 628 + WAY_BYTES + FORGE_BYTES

    fun matches(bytes: ByteArray): Boolean = bytes.size >= 4 && ByteBuffer.wrap(bytes).int == MAGIC

    /** For a snapshot that passed innerSnapshot and the VSPR decoder. */
    fun verifiedProfile(bytes:ByteArray):Int = ByteBuffer.wrap(bytes).getShort(6).toInt()

    /** Configuration only. Never use this mirror to reconstruct live geography. */
    fun verifiedForge(bytes:ByteArray):List<Int>? {
        if(verifiedProfile(bytes)!=UNIFIED)return null
        // Modern default worlds omit the Forge extension. Older 'U' worlds
        // use different geometry and cannot be recreated by an all-zero code.
        if(bytes[33].toInt()=='I'.code)return List(24) { 0 }
        if(bytes[33].toInt()!='F'.code)return null
        val start=bytes.size-FOOTER-WAY_BYTES-FORGE_BYTES+4
        return List(24) { bytes[start+it].toInt() }
    }

    /** Count only. Rust owns which sites were actually reached. */
    fun verifiedDiscoveryCount(bytes: ByteArray): Int? =
        if (verifiedProfile(bytes) == UNIFIED)
            ByteBuffer.wrap(bytes).getInt(bytes.size - FOOTER - Int.SIZE_BYTES).countOneBits()
        else null

    // Only the tagged generation choice is immutable. Old saves can gain
    // WLD1 later and must keep their legitimate pre-Chime recovery copies.
    private fun birth(bytes:ByteArray):Int {
        val b=ByteBuffer.wrap(bytes)
        val page=HEADER+b.getInt(34)
        if(page+50>bytes.size-FOOTER || b.getInt(page)!=0x574c4431)return 0
        return (bytes[page+37].toInt() and 255).takeIf { it in 0x81..0x83 } ?: 0
    }

    /** Verified library metadata only. An unlit legacy Hard world already
     * carries difficulty and a placeholder rune, never a chosen affliction. */
    fun verifiedAffliction(bytes:ByteArray):Int? {
        if(verifiedHunts(bytes)==null)return null
        val b=ByteBuffer.wrap(bytes)
        val page=HEADER+b.getInt(34)
        if(page+50>bytes.size-FOOTER || b.getInt(page)!=0x574c4431)return 0
        val flag=bytes[page+37].toInt() and 255
        return if(flag>=0x80 || b.getInt(page+46) and 1!=0)flag and 127 else 0
    }

    /** No inferred victory or unlock can enter gameplay from this mirror. */
    fun verifiedHunts(bytes:ByteArray):Pair<Int,Int>? {
        val b=ByteBuffer.wrap(bytes)
        val page=HEADER+b.getInt(34)
        if(page+4>bytes.size-FOOTER || b.getInt(page)!=0x574c4431) return 1 to 0
        if(page+50>bytes.size-FOOTER || b.getInt(page+4)!=0x43544c59 ||
            bytes[page+8].toInt()!=1 || bytes[page+9].toInt()!=1 || bytes[page+10].toInt()!=0 ||
            (0..15).any { bytes[page+11+it]!=bytes[23-it] } ||
            (0..7).any { bytes[page+27+it]!=bytes[31-it] } ||
            bytes[page+35]!=bytes[32])return null
        val flag=bytes[page+37].toInt() and 255
        if(flag !in 1..2 && (flag !in 0x81..0x83 || verifiedProfile(bytes)!=UNIFIED))return null
        val mode=bytes[page+36].toInt()
        val mask=java.lang.Long.reverseBytes(b.getLong(page+38))
        if(mode !in 0..2 || mask !in 0L..1023L)return null
        if(flag>=0x80) {
            val tools=b.getInt(page+46)
            val ascended=(mask and 255L).countOneBits()>=6
            if(tools !in 0..1 && !(tools==3 && ascended))return null
            if(tools==0 && mask!=0L || !ascended && mask and 768L!=0L)return null
            if(flag==0x81 && mask and 128L!=0L || flag==0x82 && mask and 64L!=0L)return null
            if(mask and 512L!=0L && mask and 16L==0L)return null
        }
        return mode to mask.countOneBits()
    }

    /** Call only after both envelopes have independently passed structural checks. */
    fun sameVerifiedWorld(first:ByteArray, second:ByteArray):Boolean =
        birth(first)==birth(second) && (6..33).all { first[it] == second[it] } &&
            (first[33].toInt() != 'F'.code || (1..FORGE_BYTES).all {
                first[first.size-FOOTER-WAY_BYTES-it] == second[second.size-FOOTER-WAY_BYTES-it]
            })
    fun innerSnapshot(bytes: ByteArray): ByteArray = innerSnapshot(bytes, recovery = false)
    fun innerSnapshot(bytes: ByteArray, recovery: Boolean): ByteArray {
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
            UNIFIED -> marker == 'U'.code || marker == 'I'.code || marker == 'F'.code
            else -> marker == 0
        })
        val inner = b.int
        require(inner in 74..Sandbox.MAX_SAVE_LENGTH && inner<=bytes.size-HEADER-FOOTER)
        val dataEnd = bytes.size - FOOTER
        // Keep the trailer outside every existing page's length budget.
        var tail = if (profile == UNIFIED) dataEnd - WAY_BYTES else dataEnd
        if (profile == UNIFIED) {
            require(HEADER + inner <= tail && b.getInt(tail) == WAY_MAGIC)
            require(b.getInt(tail + 4) in 0..VALID_WAYS)
            if (marker == 'F'.code) {
                tail -= FORGE_BYTES
                require(HEADER + inner <= tail && b.getInt(tail) == FORGE_MAGIC)
                val settings = (tail + 4) until (tail + FORGE_BYTES)
                require(settings.all { bytes[it].toInt() in -3..3 } && settings.any { bytes[it].toInt()!=0 })
            }
        }
        var page=HEADER+inner
        if(version==2 || version>=3 && page+4<=tail && b.getInt(page)==0x574c4431){
            require(page+50<=tail && b.getInt(page)==0x574c4431)
            // Native WLD1 cannot be downgraded, assigned an unknown type or
            // transplanted onto another profile. Legacy pages keep their
            // existing structural validation and Rust's final authority.
            val flag=bytes[page+37].toInt() and 255
            if(flag>=0x80)require(verifiedHunts(bytes)!=null)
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
            for((index,limit) in intArrayOf(65536,65536,131072).withIndex()){
                require(page+4<=tail)
                val size=b.getInt(page)
                require(size in 0..limit && size<=tail-page-4)
                if(recovery && index==1 && size!=0){
                    // Only ordinary HRT1. Family, fires and vaults may precede
                    // the hearth. HRT2 always ends in OAT1 + the Hero UUID,
                    // even after retirement or succession.
                    val end=page+4+size
                    require(size>=59 && b.getInt(end-20)!=0x4f415431)
                    require((0..minOf(1024,(size-59)/44)).any { packs ->
                        val start=end-59-44*packs
                        b.getInt(start)==0x48525431 && b.getShort(start+57).toInt()==packs &&
                            (0..15).all { bytes[start+4+it]==bytes[8+it] }
                    })
                }
                page+=4+size
            }
        }
        require(page==tail)
        require(b.getInt(HEADER) == VSPR && b.getInt(HEADER + 4) in 3..6 && b.getLong(HEADER + 8) == seed)
        if (b.getInt(HEADER + 4) == 6) {
            require(Sandbox.validVeinFrame(b.getInt(HEADER + 57), inner, continental = true))
            require(b.getLong(HEADER + 61) == seed)
            require((0 until 16).all { bytes[HEADER + 69 + it] == bytes[8 + it] })
        }
        val crc = CRC32().apply { update(bytes, 0, dataEnd) }.value.toInt()
        require(b.getInt(dataEnd) == crc)
        return bytes.copyOfRange(HEADER, HEADER+inner)
    }
}
