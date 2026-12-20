package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32

private fun wrapForTest(seed: Long, id: Int, snapshot: ByteArray): ByteArray {
    val bytes = ByteArray(42 + snapshot.size)
    val b = ByteBuffer.wrap(bytes)
    b.putInt(0x56504331).putShort(1).putShort(1)
    repeat(16) { b.put(id.toByte()) }
    b.putLong(seed).put(0).put(0).putInt(snapshot.size).put(snapshot)
    b.putInt(CRC32().apply { update(bytes, 0, bytes.size - 4) }.value.toInt())
    return bytes
}

fun main() {
    val folder = Files.createTempDirectory("overdrive-save-test")
    try {
        val dir = SlotDirectory(folder)
        val seed = -764L
        val snapshot = Sandbox.begin(seed).encode()
        val continental = wrapForTest(seed, 1, snapshot)
        val isolated = wrapForTest(seed, 2, snapshot)
        check(runCatching { Sandbox.decode(continental) }.isFailure) // Classic/portable parser stays strict.
        check(dir.createContinentalWithReceipt(WorldSlot.LEGACY, continental).status == WorldCreationStatus.NOT_CREATED)
        check(dir.createContinentalWithReceipt(WorldSlot.ONE, continental).status == WorldCreationStatus.CREATED)
        check(dir.createContinentalWithReceipt(WorldSlot.TWO, isolated).status == WorldCreationStatus.CREATED)
        check(dir.createContinentalWithReceipt(WorldSlot.ONE, isolated).status == WorldCreationStatus.NOT_CREATED)
        check(dir.files(WorldSlot.ONE).primary.bytes!!.contentEquals(continental))
        check(dir.files(WorldSlot.TWO).primary.bytes!!.contentEquals(isolated))
        check(dir.open(WorldSlot.ONE).world!!.encodeOrNull() == null) // A mirror must not write Classic bytes.

        var created = false
        val backend = object : NativeSessionBackend {
            override val isActive = true
            override fun worldBegin(seed: Long): Long { created = true; return 0 }
            override fun worldDecode(bytes: ByteArray): Long = if (bytes.contentEquals(continental)) 8 else 0
            override fun worldEncode(): ByteArray = continental
            override fun readSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray): Int {
                val original = Sandbox.decode(snapshot)
                outPose3[0] = original.x
                outPose3[1] = original.y
                outMeta4[0] = original.clockTicks
                for (m in Tile.entries) outInv6[m.ordinal] = original.count(m)
                return 0
            }
        }
        val loader = WorldSessionLoader()
        val reopened = loader.loadSlot(WorldSlot.ONE, dir.files(WorldSlot.ONE), WorldLoadProvenance.OPEN, backend = backend)
        check(reopened is SessionLoadOutcome.Ready && reopened.sessionId == 8L && reopened.mayAutosave)
        val refused = loader.loadSlot(WorldSlot.TWO, dir.files(WorldSlot.TWO), WorldLoadProvenance.OPEN, backend = backend)
        check(refused is SessionLoadOutcome.Failed && refused.originalPreserved && !created)

        val bad = continental.copyOf().also { it[7] = 6 }
        check(dir.createContinentalWithReceipt(WorldSlot.THREE, bad).status == WorldCreationStatus.NOT_CREATED)
        check(dir.files(WorldSlot.THREE).vacant)

        // M3 P0: VPC1 wrapping VSPR v5 (road journal + Living Planet minerals/tool_tier).
        val v5Body = ByteArray(104)
        val vb = ByteBuffer.wrap(v5Body)
        vb.put(snapshot, 0, 57).putInt(0).put(snapshot, 61, 9)
        vb.putInt(4, 5)
        vb.putInt(0).putInt(0).putLong(-1L) // zero valid road journal
        vb.put(2.toByte()).put(2.toByte()).putInt(3).putInt(2).putInt(1) // Medium, Copper Pick, flint/copper/iron
        vb.putInt(CRC32().apply { update(v5Body, 0, v5Body.size - 4) }.value.toInt())
        val vpc5 = wrapForTest(seed, 3, v5Body)
        check(ContinentalSlotSave.innerSnapshot(vpc5).contentEquals(v5Body))
        check(Sandbox.decode(ContinentalSlotSave.innerSnapshot(vpc5)).encode().contentEquals(v5Body))
        check(dir.createContinentalWithReceipt(WorldSlot.THREE, vpc5).status == WorldCreationStatus.CREATED)

        // Reject VPC1(v6) with valid outer CRC.
        val v6Body = v5Body.copyOf().also {
            ByteBuffer.wrap(it).putInt(4, 6)
            ByteBuffer.wrap(it).putInt(it.size - 4, CRC32().apply { update(it, 0, it.size - 4) }.value.toInt())
        }
        check(runCatching { ContinentalSlotSave.innerSnapshot(wrapForTest(seed, 3, v6Body)) }.isFailure)
        // Reject seed mismatch between VPC1 header and inner VSPR v5.
        check(runCatching { ContinentalSlotSave.innerSnapshot(wrapForTest(seed + 1, 3, v5Body)) }.isFailure)
        // Reject valid outer CRC with corrupt inner VSPR CRC.
        val badInner = vpc5.copyOf().also {
            it[it.size - 5] = (it[it.size - 5].toInt() xor 0xFF).toByte()
            ByteBuffer.wrap(it).putInt(it.size - 4, CRC32().apply { update(it, 0, it.size - 4) }.value.toInt())
        }
        check(runCatching { Sandbox.decode(ContinentalSlotSave.innerSnapshot(badInner)) }.isFailure)
        println("CONTINENTAL_SLOT_SAVE_PASS (including VPC1+VSPR v5 & negative controls)")
    } finally {
        folder.toFile().deleteRecursively()
    }
}
