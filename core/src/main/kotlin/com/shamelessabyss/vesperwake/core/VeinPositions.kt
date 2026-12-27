package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer

/**
 * VSPR v6 coordinate columns. A small list contains raw sorted u32 positions.
 * A large list starts with an Elias–Fano bitmap, whose ith set bit is located
 * at i + high[i]. Each row then stores the low u16 followed by its usual tile,
 * if any. See vesper_world/vein_save.rs for the matching Rust layout.
 */
internal class VeinPositions(private val bytes: ByteBuffer, n: Int, writing: Boolean = false) {
    companion object {
        private const val LAST_HIGH = 16383
        private fun bitmapBytes(n: Int) = if (n <= 2048) 0 else (LAST_HIGH + n + 7) / 8
        private fun coords(n: Int) = if (n <= 2048) n * 4 else n * 2 + bitmapBytes(n)
        fun size(edits: Int, veins: Int, continental: Boolean) =
            104 + 8 + (if (continental) 16 else 0) + edits + coords(edits) + coords(veins)
    }

    private val start = bytes.position()
    private val length = bitmapBytes(n)
    private var bit = 0
    private var index = 0

    init {
        if (length > 0) {
            require(length <= bytes.remaining())
            if (!writing) {
                var marks = 0
                for (i in start until start + length) marks += bytes.get(i).countOneBits()
                require(marks == n)
            }
            bytes.position(start + length)
        }
    }

    fun read(): Int {
        if (length == 0) return bytes.int
        while (bit < length * 8 && bytes.get(start + bit / 8).toInt() and (1 shl (bit % 8)) == 0) bit++
        val high = bit - index
        require(bit < length * 8 && high in 0..LAST_HIGH)
        bit++
        index++
        return (high shl 16) or (bytes.short.toInt() and 65535)
    }

    /** Output buffers always start zero-filled. */
    fun write(word: Int) {
        if (length == 0) {
            bytes.putInt(word)
            return
        }
        val pos = index++ + (word ushr 16)
        val at = start + pos / 8
        bytes.put(at, (bytes.get(at).toInt() or (1 shl (pos % 8))).toByte())
        bytes.putShort(word.toShort())
    }
}
