package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.file.Files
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
    // Same resealed non-deposit as Rust continental_checks_actual_deposit_and_both_crcs.
    // The slot is structurally valid. Only the native generator knows its geology.
    val nonOre = restored.copyOf()
    ByteBuffer.wrap(nonOre).putInt(marker, 0x20001000)
    seal(nonOre, start, end)
    seal(nonOre)
    val beforeEnd = start + ByteBuffer.wrap(shaft).getInt(34)
    val otherOwner = shaft.copyOf().also {
        it[8] = 0x24
        it[beforeEnd + 4] = 0x24 // matching RRT1
        seal(it)
    }
    val otherGeneration = shaft.copyOf().also { it[33] = 'U'.code.toByte(); seal(it) }
    val future = shaft.copyOf().also {
        ByteBuffer.wrap(it).putLong(start + 61 + 13 * 9, after.clockTicks + 1)
        seal(it, start, beforeEnd)
        seal(it)
    }
    checkVeinRecovery(nonOre, shaft, restored, listOf(otherOwner, otherGeneration, future))
    // A native collision rejection can also occur before any vein was
    // restored. Exercise the same explicit, token-bound path for v4 and v5.
    val oldEnd = beforeEnd - 14 // v4 omits the Living Planet tail
    val v4 = (shaft.copyOf(oldEnd - 4) + shaft.copyOfRange(beforeEnd - 4, shaft.size)).also {
        ByteBuffer.wrap(it).putInt(34,oldEnd - start).putInt(start + 4,4)
        seal(it,start,oldEnd)
        seal(it)
    }
    for (prior in listOf(v4, shaft)) {
        val innerEnd = start + ByteBuffer.wrap(prior).getInt(34)
        fun shifted(x:Double) = prior.copyOf().also {
            ByteBuffer.wrap(it).putDouble(start + 16,x)
            seal(it,start,innerEnd)
            seal(it)
        }
        val hearthSize = innerEnd + 32 + ByteBuffer.wrap(prior).getInt(innerEnd + 28)
        val hearth = hearthSize + 4
        check(ByteBuffer.wrap(prior).getInt(hearthSize)==59)
        val oath = (prior.copyOf(hearth+59) + "OAT1".toByteArray() + ByteArray(16){45} +
            prior.copyOfRange(hearth+59,prior.size)).also {
            ByteBuffer.wrap(it).putInt(hearthSize,79).putInt(hearth,0x48525432)
            seal(it)
        }
        checkVeinRecovery(shifted(39.236), prior, shifted(39.6), listOf(otherOwner,otherGeneration,future,oath))
        check(runCatching { ContinentalSlotSave.innerSnapshot(oath,recovery=true) }.isFailure)
    }
    for (continental in listOf(false, true)) {
        val size = if (continental) 73344 else 73328
        check(Sandbox.validVeinFrame(0x50002000, size, continental) && size <= Sandbox.MAX_SAVE_LENGTH)
        check(!Sandbox.validVeinFrame(0x50012000, VeinPositions.size(8192, 20481, continental), continental))
        check(!Sandbox.validVeinFrame(0x50002001, VeinPositions.size(8193, 20480, continental), continental))
    }
    println("VEIN_SAVE_PASS v5 -> v6 same-world commit, verified slots, Classic portable, malformed journals")
}

private fun checkVeinRecovery(rejected: ByteArray, previous: ByteArray, latest: ByteArray, unsafe: List<ByteArray>) {
    val root = Files.createTempDirectory("vein-recovery")
    val slot = WorldSlot.ONE
    val dir = SlotDirectory(root)
    val primary = root.resolve(slot.basename)
    val verified = root.resolve(slot.basename + ".verified")
    val staged = root.resolve(slot.basename + ".new")
    val platform = root.resolve(slot.basename + ".bak")
    val seen = mutableListOf<ByteArray>()
    val backend = object : NativeSessionBackend {
        override val isActive = true
        var refusePrevious = false
        override fun worldBegin(seed: Long): Long = error("no new worlds in recovery")
        override fun worldEncode(): ByteArray = error("no writes in recovery")
        override fun worldDecode(bytes: ByteArray): Long {
            seen.add(bytes)
            return when {
                bytes.contentEquals(rejected) -> 0
                bytes.contentEquals(previous) -> if (refusePrevious) 0 else 7
                bytes.contentEquals(latest) -> 8
                else -> error("unexpected recovery candidate")
            }
        }
        override fun readSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray): Int {
            val world = Sandbox.decodeNativeSlotMirror(seen.last())
            outPose3[0] = world.x
            outPose3[1] = world.y
            outMeta4[0] = world.clockTicks
            for (tile in Tile.entries) outInv6[tile.ordinal] = world.count(tile)
            return 0
        }
    }
    val loader = WorldSessionLoader()
    fun load(intent: WorldLoadProvenance) =
        loader.loadStoredSlot(dir, slot, dir.files(slot), intent, backend = backend)
    fun offer(available: Boolean = true) {
        seen.clear()
        val failed = load(WorldLoadProvenance.OPEN)
        check(failed is SessionLoadOutcome.Failed && failed.reason == "native_world_decode_failed")
        check(failed.originalPreserved && failed.recoverableBackup == available)
        check(seen.single().contentEquals(rejected))
    }
    fun deny() {
        seen.clear()
        val failed = load(WorldLoadProvenance.RESTORE)
        check(failed is SessionLoadOutcome.Failed && failed.originalPreserved && !failed.recoverableBackup)
        check(seen.isEmpty())
    }
    try {
        check(dir.createContinentalWithReceipt(slot, previous).status == WorldCreationStatus.CREATED)
        check(dir.commitCurrent(slot, previous, latest))
        Files.write(primary, rejected) // external damage after a legitimate rotating commit
        check(dir.open(slot).state == SlotState.READY && !dir.files(slot).backup.exists)
        deny() // No prior native refusal.
        offer()
        val ready = load(WorldLoadProvenance.RESTORE)
        check(ready is SessionLoadOutcome.Ready && !ready.mayAutosave && ready.sessionId == 7L)
        check(seen.size == 2 && seen.last().contentEquals(previous))
        check(Files.readAllBytes(primary).contentEquals(rejected) && Files.readAllBytes(verified).contentEquals(previous))
        deny() // One confirmation per offer.
        offer()
        loader.issueToken()
        deny()
        offer()
        Files.write(primary, latest)
        deny()
        val healthy = load(WorldLoadProvenance.RETRY)
        check(healthy is SessionLoadOutcome.Ready && healthy.mayAutosave && healthy.sessionId == 8L)
        Files.write(primary, rejected)
        offer()
        Files.write(verified, latest) // Different bytes, still same owner, clock and generation.
        deny()
        for (bytes in unsafe) {
            Sandbox.decodeNativeSlotMirror(bytes)
            Files.write(verified, bytes)
            offer(false)
        }
        Files.write(verified, previous)
        for (file in listOf(staged, platform)) {
            Files.write(file, byteArrayOf(1))
            offer(false)
            Files.delete(file)
        }
        offer()
        backend.refusePrevious = true
        val blocked = load(WorldLoadProvenance.RESTORE)
        check(blocked is SessionLoadOutcome.Failed && blocked.reason == "native_world_decode_failed")
        check(!blocked.recoverableBackup && seen.size == 2 && seen.last().contentEquals(previous))
        check(Files.readAllBytes(primary).contentEquals(rejected) && Files.readAllBytes(verified).contentEquals(previous))
        println("VEIN_NATIVE_RECOVERY_PASS explicit read-only, owner, generation, clock, file and token checks")
    } finally {
        for (file in listOf(staged, platform, verified, primary, root)) Files.deleteIfExists(file)
    }
}
