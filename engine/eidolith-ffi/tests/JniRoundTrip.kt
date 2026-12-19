// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import java.io.File
import java.nio.ByteBuffer

private fun unhex(value: String): ByteArray {
    check(value.length % 2 == 0)
    return value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

private fun direct(bytes: ByteArray): ByteBuffer =
    ByteBuffer.allocateDirect(bytes.size).put(bytes).apply { flip() }

fun main(args: Array<String>) {
    val fixture = unhex(File(args[0]).readText().trim())
    val golden = unhex("4544463103000200efffffff4100000006000500000000000000020003000400050000030504030601000400030002000500")
    val allocated = ByteBuffer.allocateDirect(123)
    val marker = 0x5A.toByte()
    for (i in 0 until allocated.capacity()) allocated.put(i, marker)
    val output = allocated.duplicate().apply { position(7); limit(91) }
    val inputBacking = ByteBuffer.allocateDirect(fixture.size + 10).apply {
        position(3)
        put(fixture)
        limit(position())
        position(3)
    }
    val input = inputBacking.slice().asReadOnlyBuffer()
    if (args.size > 1 && args[1] == "--unavailable") {
        check(EidolithJniLab.prepare(input, output) == EidolithJniLab.NATIVE_UNAVAILABLE)
        check(allocated.get(7) == marker)
        println("EIDOLITH JNI FALLBACK PASS: missing native library is optional")
        return
    }
    check(EidolithJniLab.prepare(input, output) == golden.size)
    check(ByteArray(golden.size) { allocated.get(7 + it) }.contentEquals(golden))
    check(allocated.get(6) == marker && allocated.get(7 + golden.size) == marker)
    check(input.position() == 0 && input.limit() == fixture.size)
    check(output.position() == 7 && output.limit() == 91)

    fun assertNoWrite(action: () -> Int, expected: Int) {
        val before = ByteArray(allocated.capacity()) { allocated.get(it) }
        check(action() == expected)
        check(before.contentEquals(ByteArray(allocated.capacity()) { allocated.get(it) }))
    }
    assertNoWrite({ EidolithJniLab.prepare(ByteBuffer.wrap(fixture), output) }, EidolithJniLab.BAD_BUFFER)
    assertNoWrite({ EidolithJniLab.prepare(input, output.asReadOnlyBuffer()) }, EidolithJniLab.BAD_BUFFER)
    assertNoWrite({
        EidolithJniLab.prepare(input, output.duplicate().apply { limit(position() + 49) })
    }, EidolithJniLab.OUTPUT_TOO_SMALL)
    val invalidFlag = fixture.clone().apply { this[17] = 1 }
    assertNoWrite({ EidolithJniLab.prepare(direct(invalidFlag), output) }, EidolithJniLab.BAD_PACKET)

    val sameStorage = ByteBuffer.allocateDirect(112).apply { put(fixture); position(0) }
    val sameInput = sameStorage.duplicate().apply { limit(fixture.size) }.asReadOnlyBuffer()
    val overlaps = sameStorage.duplicate().apply { position(fixture.size - 1) }
    val adjacent = sameStorage.duplicate().apply { position(fixture.size) }
    check(EidolithJniLab.prepare(sameInput, overlaps) == EidolithJniLab.BAD_BUFFER)
    check(EidolithJniLab.prepare(sameInput, adjacent) == golden.size)
    check(ByteArray(fixture.size) { sameStorage.get(it) }.contentEquals(fixture))
    check(ByteArray(golden.size) { sameStorage.get(fixture.size + it) }.contentEquals(golden))

    // Bypass convenience checks to ensure the private native boundary itself
    // rejects read-only direct output, heap buffers, and invalid byte windows.
    val raw = EidolithJniLab::class.java.getDeclaredMethod(
        "nativeFrame", ByteBuffer::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
        ByteBuffer::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
    ).apply { isAccessible = true }
    fun invoke(src: ByteBuffer?, start: Int, len: Int, dst: ByteBuffer?, at: Int, cap: Int): Int =
        raw.invoke(null, src, start, len, dst, at, cap) as Int
    assertNoWrite({ invoke(input, 0, fixture.size, output.asReadOnlyBuffer(), 7, 84) }, EidolithJniLab.BAD_BUFFER)
    assertNoWrite({ invoke(ByteBuffer.wrap(fixture), 0, fixture.size, output, 7, 84) }, EidolithJniLab.BAD_BUFFER)
    assertNoWrite({ invoke(null, 0, fixture.size, output, 7, 84) }, EidolithJniLab.BAD_BUFFER)
    assertNoWrite({ invoke(input, 0, fixture.size, output, -1, 84) }, EidolithJniLab.BAD_BUFFER)
    assertNoWrite({ invoke(input, 3, fixture.size, output, 7, 84) }, EidolithJniLab.BAD_BUFFER)
    assertNoWrite({ invoke(input, 0, fixture.size, output, 7, Int.MAX_VALUE) }, EidolithJniLab.BAD_BUFFER)
    println("EIDOLITH HOST JNI ROUNDTRIP PASS: actual Kotlin→JVM JNI→C++→Rust, golden, guard cases, no writes on errors")
}
