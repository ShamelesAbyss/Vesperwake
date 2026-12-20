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
    private const val TERRAIN_PROFILE_MAX = 2
    const val MAX_BYTES = HEADER + Sandbox.MAX_SAVE_LENGTH + FOOTER + 50

    fun matches(bytes: ByteArray): Boolean = bytes.size >= 4 && ByteBuffer.wrap(bytes).int == MAGIC

    /** Call only after both envelopes have independently passed structural checks. */
    fun sameVerifiedWorld(first:ByteArray, second:ByteArray):Boolean =
        (6..32).all { first[it] == second[it] }
    fun innerSnapshot(bytes: ByteArray): ByteArray {
        require(bytes.size in (HEADER + 74 + FOOTER)..MAX_BYTES)
        val b = ByteBuffer.wrap(bytes)
        require(b.int == MAGIC)
        val version = b.short.toInt()
        require(version in FORMAT..2 && b.short.toInt() in TERRAIN_PROFILE_MIN..TERRAIN_PROFILE_MAX)
        var idSet = false
        repeat(16) { if (b.get() != 0.toByte()) idSet = true }
        require(idSet)
        val seed = b.long
        require(b.get().toInt() in 0..6 && b.get() == 0.toByte())
        val inner = b.int
        require(inner in 74..Sandbox.MAX_SAVE_LENGTH && inner == bytes.size - HEADER - FOOTER - (if (version == 2) 50 else 0))
        if (version == 2) require(b.getInt(HEADER + inner) == 0x574c4431)
        require(b.getInt(HEADER) == VSPR && b.getInt(HEADER + 4) in 3..5 && b.getLong(HEADER + 8) == seed)
        val dataEnd = bytes.size - FOOTER
        val crc = CRC32().apply { update(bytes, 0, dataEnd) }.value.toInt()
        require(b.getInt(dataEnd) == crc)
        return bytes.copyOfRange(HEADER, HEADER+inner)
    }
}
