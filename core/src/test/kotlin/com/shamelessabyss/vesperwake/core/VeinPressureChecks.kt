package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

/** The Rust codec uses these same independent high/low and size vectors. */
internal fun checkVeinPressure() {
    for ((n, crc) in listOf(2048 to 0xe7438d99L, 2049 to 0x1094fe7bL,
        8192 to 0x421fce0cL, 20480 to 0x0d384d89L)) {
        val data = ByteArray(VeinPositions.size(0, n, false) - 112)
        val writer = VeinPositions(ByteBuffer.wrap(data), n, writing = true)
        fun position(i: Int) = (i * 0x3fffffffL / (n - 1)).toInt()
        repeat(n) { writer.write(position(it)) }
        check(CRC32().apply { update(data) }.value == crc)
        fun read(bytes: ByteArray): Int {
            val b = ByteBuffer.wrap(bytes)
            val reader = VeinPositions(b, n)
            var last = -1
            repeat(n) { last = reader.read() }
            check(!b.hasRemaining())
            return last
        }
        check(read(data) == position(n - 1))
        check(runCatching { read(data.copyOf(data.size - 1)) }.isFailure)
        if (n > 2048) {
            val missing = data.copyOf()
            missing[0] = (missing[0].toInt() xor 1).toByte()
            check(runCatching { read(missing) }.isFailure)
        }
        if (n == 8192) {
            // Move the last valid prefix up one bit. The count is unchanged.
            data[3071] = (data[3071].toInt() xor 0xc0).toByte()
            check(runCatching { read(data) }.isFailure)
        }
    }
    println("VEIN_PRESSURE_PASS raw and dense boundaries, truncation, missing bit and invalid high-page padding")
}
