package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.security.MessageDigest

/** One original Sandbox save in a bounded binary envelope. SHA-256 is for integrity, not authorship. */
object PortableWorldSave {
    const val VERSION=1
    const val HEADER_BYTES=41
    const val MAX_ENVELOPE_BYTES=HEADER_BYTES+Sandbox.MAX_SAVE_LENGTH
    private const val MAGIC=0x56575345 // VWSE
    private const val MIN_SAVE_BYTES=65
    private const val DIGEST_BYTES=32

    class Verified internal constructor(val seed:Long,val saveVersion:Int,private val original:ByteArray) {
        fun originalBytes():ByteArray=original.copyOf()
    }

    fun encode(committed:ByteArray):ByteArray {
        require(committed.size in MIN_SAVE_BYTES..Sandbox.MAX_SAVE_LENGTH) { "Invalid save length" }
        val bytes=committed.copyOf()
        Sandbox.decode(bytes)
        return ByteBuffer.allocate(HEADER_BYTES+bytes.size).putInt(MAGIC).put(VERSION.toByte())
            .putInt(bytes.size).put(digest(bytes)).put(bytes).array()
    }

    fun decode(envelope:ByteArray):Verified {
        require(envelope.size in (HEADER_BYTES+MIN_SAVE_BYTES)..MAX_ENVELOPE_BYTES) { "Invalid envelope length" }
        val input=ByteBuffer.wrap(envelope)
        require(input.int==MAGIC) { "Unknown envelope" }
        require(input.get().toInt()==VERSION) { "Unsupported envelope version" }
        val length=input.int
        require(length in MIN_SAVE_BYTES..Sandbox.MAX_SAVE_LENGTH && length==envelope.size-HEADER_BYTES) {
            "Envelope payload length does not match"
        }
        val expected=ByteArray(DIGEST_BYTES).also{input.get(it)}
        val bytes=ByteArray(length).also{input.get(it)}
        require(MessageDigest.isEqual(expected,digest(bytes))) { "Save checksum did not match" }
        val validated=Sandbox.decode(bytes)
        return Verified(validated.seed,ByteBuffer.wrap(bytes).getInt(4),bytes)
    }

    private fun digest(bytes:ByteArray):ByteArray=MessageDigest.getInstance("SHA-256").digest(bytes)
}
