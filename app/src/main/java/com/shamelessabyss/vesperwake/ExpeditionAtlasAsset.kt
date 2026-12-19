// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.res.AssetManager
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** Shared immutable transport for the native Expedition Vulkan and GLES presenters. */
internal object ExpeditionAtlasAsset {
    const val FRAME_ROW_BYTES = 512 * 4
    const val TERRAIN_BYTES = 448 * 420 * 4
    const val SURVEYOR_BYTES = 324 * 156 * 4
    const val STATIC_BYTES = 512 * 468 * 4 - FRAME_ROW_BYTES
    const val PADDING_BYTES = STATIC_BYTES - TERRAIN_BYTES - SURVEYOR_BYTES
    private const val PACKED_BYTES = 22_598
    private const val PACKED_SHA = "bd2d8cc9b13dfaab78ae0919a5cc6ee42a025d72c6e4ae696b420fe6be1a6104"
    private const val STATIC_SHA = "5697443b2e2e24f4fe48374af93350122fdf49f6989751a8c05a5ce59a04cd65"

    /**
     * Decode once on a preparation worker, before either backend is admitted.
     * Position zero is terrain pixel (0,0), NOT frame word zero.
     * Retain the direct buffer through the native upload lifetime.
     */
    fun load(assets: AssetManager): ByteBuffer =
        assets.open("eidolith/expedition_atlas.rgba.gz").use(::decode)

    /** Does not close caller-owned input. A rejected payload yields no usable buffer. */
    fun decode(input: InputStream): ByteBuffer {
        val compressed = readExact(input, PACKED_BYTES)
        require(digest(compressed) == PACKED_SHA) { "Expedition atlas compressed identity mismatch" }
        val exact = GZIPInputStream(ByteArrayInputStream(compressed)).use {
            readExact(it, STATIC_BYTES)
        }
        require(digest(exact) == STATIC_SHA) { "Expedition atlas RGBA identity mismatch" }
        // Never expose the writable allocation or a writable array alias.
        val out = ByteBuffer.allocateDirect(STATIC_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        out.put(exact)
        out.flip()
        return out.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun readExact(input: InputStream, size: Int): ByteArray {
        val result = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val count = input.read(result, offset, size - offset)
            if (count <= 0) throw EOFException("Incomplete Expedition atlas")
            offset += count
        }
        require(input.read() == -1) { "Oversized Expedition atlas" }
        return result
    }

    private fun digest(bytes: ByteArray): String {
        val hex = "0123456789abcdef"
        return buildString(64) {
            for (byte in MessageDigest.getInstance("SHA-256").digest(bytes)) {
                val value = byte.toInt() and 255
                append(hex[value ushr 4])
                append(hex[value and 15])
            }
        }
    }
}
