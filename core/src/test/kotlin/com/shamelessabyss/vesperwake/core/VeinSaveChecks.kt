package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

/** These exact bytes also run in the Rust authority's tests/vein_save.rs. */
internal fun checkVeinReadback(dir: SlotDirectory) {
    fun fixture(name: String): ByteArray {
        val stream = checkNotNull(Sandbox::class.java.getResourceAsStream("/vein_$name.hex"))
        return stream.bufferedReader().use { it.readLines().joinToString("") }
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
    fun seal(bytes: ByteArray, from: Int = 0, end: Int = bytes.size) {
        val crc = CRC32().apply { update(bytes, from, end - from - 4) }
        ByteBuffer.wrap(bytes).putInt(end - 4, crc.value.toInt())
    }
    val classic = fixture("classic_v6")
    val g = Sandbox.decode(classic)
    check(g.encode().contentEquals(classic))
    check(g.tile(-6, 14) == Tile.STONE && g.tile(-5, 47) == Tile.STONE && g.tile(-4, 26) == Tile.AIR)
    val portable = PortableWorldSave.decode(PortableWorldSave.encode(classic))
    check(portable.saveVersion == 6 && portable.seed == 142L && portable.originalBytes().contentEquals(classic))
    for ((at, word) in listOf(4 to 5, 4 to 7, 57 to 1, 57 to 0x20010001, 57 to 0x32001,
        12 to 296, 65 to 296, 69 to -1, 74 to 0, 78 to 0x0ffffa8e, 82 to 0x10000080)) {
        val bad = classic.copyOf()
        ByteBuffer.wrap(bad).putInt(at, word)
        seal(bad)
        check(runCatching { PortableWorldSave.encode(bad) }.isFailure)
    }

    // Real seed 142. A v5 open hole becomes v6 after replacing its copper with one Stone.
    val shaft = fixture("continental_v5")
    val restored = fixture("continental_v6")
    val slot = WorldSlot.ONE
    check(dir.createContinentalWithReceipt(slot, shaft, expectedProfile = 5).status == WorldCreationStatus.CREATED)
    val before = checkNotNull(dir.open(slot).world)
    check(dir.commitCurrent(slot, shaft, restored))
    check(!dir.commitCurrent(slot, shaft, shaft))
    check(dir.files(slot).primary.bytes!!.contentEquals(restored))
    val after = checkNotNull(dir.open(slot).world)
    check(after.seed == before.seed && after.clockTicks == before.clockTicks + 1)
    check(after.count(Tile.STONE) == before.count(Tile.STONE) - 1)
    check(after.savedDiscoveryCount == 1 && after.savedForge == List(24) { 0 })
    check(after.encodeOrNull() == null && dir.previewPortableExport(slot) == null)
    check(runCatching { PortableWorldSave.encode(restored) }.isFailure)
    val start = 38
    val end = start + ByteBuffer.wrap(restored).getInt(34)
    val first = start + 85
    val marker = first + 12 * 5
    fun reject(bad: ByteArray) {
        seal(bad)
        check(runCatching { Sandbox.decodeNativeSlotMirror(bad) }.isFailure)
        check(!dir.commitCurrent(slot, restored, bad))
        check(dir.files(slot).primary.bytes!!.contentEquals(restored))
    }
    for ((at, word) in listOf(start + 4 to 7, start + 57 to 12, 8 to 1, start + 69 to 1,
        start + 65 to 296, first to 0x40000000,
        first + 5 to 0x20055002, marker to 0x20055002, marker to 0x1f001000)) {
        val bad = restored.copyOf()
        ByteBuffer.wrap(bad).putInt(at, word)
        seal(bad, start, end)
        reject(bad)
    }
    reject(restored.copyOf().also { it[end - 1] = (it[end - 1].toInt() xor 1).toByte() })
    for (continental in listOf(false, true)) {
        val size = if (continental) 73344 else 73328
        check(Sandbox.validVeinFrame(0x50002000, size, continental) && size <= Sandbox.MAX_SAVE_LENGTH)
        check(!Sandbox.validVeinFrame(0x50012000, VeinPositions.size(8192, 20481, continental), continental))
        check(!Sandbox.validVeinFrame(0x50002001, VeinPositions.size(8193, 20480, continental), continental))
    }
    println("VEIN_SAVE_PASS v5 -> v6 same-world commit, verified slots, Classic portable, malformed journals")
}
