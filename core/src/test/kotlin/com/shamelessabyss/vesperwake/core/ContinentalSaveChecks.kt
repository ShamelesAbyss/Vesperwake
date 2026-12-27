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

// Same production bytes as engine/eidolith/tests/continental_leat_codec.rs.
// Rust owns the body of each page. The mirror checks the page directory,
// nested CRC and world identities before handing the entire slot to Rust.
private fun checkLeatReadback(dir: SlotDirectory) {
    val stream = checkNotNull(ContinentalSlotSave::class.java.getResourceAsStream("/deep_country_leat.hex"))
    val hex = stream.bufferedReader().use { it.readLines().joinToString("") }
    val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    val b = ByteBuffer.wrap(bytes)
    check(b.getShort(4).toInt() == 4 && b.getShort(6).toInt() == 2)
    check(ContinentalSlotSave.MAX_BYTES == 337256 + 28)
    val start = 38 + b.getInt(34)
    val roots = start + b.getInt(start + 4)
    check(b.getInt(start) == 0x4c455431 && b.getInt(roots) == 0x52525431)
    val original = bytes.copyOf()
    val mirror = Sandbox.decodeNativeSlotMirror(bytes)
    check(mirror.seed == 40101L && mirror.clockTicks == 252L && mirror.encodeOrNull() == null)
    check(dir.createContinentalWithReceipt(WorldSlot.ONE, bytes).status == WorldCreationStatus.CREATED)
    check(dir.files(WorldSlot.ONE).primary.bytes!!.contentEquals(original))
    check(dir.open(WorldSlot.ONE).world!!.clockTicks == 252L)
    check(dir.previewPortableExport(WorldSlot.ONE)==null)
    val extra=WorldSlot.numbered(84)
    val secondWorld=wrapForTest(-40101L,45,Sandbox.begin(-40101L).encode())
    check(dir.createContinentalWithReceipt(extra,secondWorld).status==WorldCreationStatus.CREATED)
    check(extra in dir.slots() && dir.open(extra).seed == -40101L)
    check(dir.previewPortableExport(extra)==null)
    check(!dir.commitCurrent(extra,secondWorld,original))
    check(dir.files(extra).primary.bytes!!.contentEquals(secondWorld))
    fun refuse(bad: ByteArray) {
        val end = bad.size - 4
        val crc = CRC32().apply { update(bad, 0, end) }.value.toInt()
        ByteBuffer.wrap(bad).putInt(end, crc)
        check(runCatching { Sandbox.decodeNativeSlotMirror(bad) }.isFailure)
        check(dir.createContinentalWithReceipt(WorldSlot.TWO, bad).status == WorldCreationStatus.NOT_CREATED)
        check(dir.files(WorldSlot.TWO).vacant)
    }
    // A same-seed slot must not accept foreign LET1 or RRT1 pages, even
    // when both pages agree with each other and the outer CRC is correct.
    for (ids in listOf(listOf(start + 8), listOf(roots + 4), listOf(start + 8, roots + 4))) {
        val bad = bytes.copyOf()
        for (offset in ids) bad.fill(30.toByte(), offset, offset + 16)
        refuse(bad)
    }
    for (i in listOf(5, 7, start, start + 44, roots - 1, roots, roots + 20)) {
        val bad = bytes.copyOf()
        bad[i] = (bad[i].toInt() xor 1).toByte()
        refuse(bad)
    }
    for (n in listOf(-1, 137, 139, 513, Int.MAX_VALUE)) {
        refuse(bytes.copyOf().also { ByteBuffer.wrap(it).putInt(start + 4, n) })
    }
    var page = roots + 28
    for (max in listOf(65536, 65536, 131072)) {
        for (n in listOf(-1, max + 1, Int.MAX_VALUE)) {
            refuse(bytes.copyOf().also { ByteBuffer.wrap(it).putInt(page, n) })
        }
        page += 4 + b.getInt(page)
    }
    check(page == bytes.size - 4)
    for (n in listOf(start + 7, roots - 1, roots + 39, page, ContinentalSlotSave.MAX_BYTES + 1)) {
        refuse(bytes.copyOf(n))
    }
    check(dir.files(WorldSlot.ONE).primary.bytes!!.contentEquals(original))
    println("CONTINENTAL_LEAT_READBACK_PASS")
}

// Structural fixtures exercise the mirror only. Rust owns generation and discovery.
private fun checkWaypoints(dir: SlotDirectory) {
    val base = wrapForTest(142L, 5, Sandbox.begin(142L).encode())
    val trailer = base.size - 4
    fun seal(bytes: ByteArray): ByteArray {
        val end = bytes.size - 4
        ByteBuffer.wrap(bytes).putInt(end, CRC32().apply { update(bytes, 0, end) }.value.toInt())
        return bytes
    }
    fun saved(mask: Int, profile: Int = 5, marker: Char = 'U'): ByteArray {
        val bytes = base.copyOf(base.size + 8)
        ByteBuffer.wrap(bytes).putShort(6, profile.toShort()).put(33, marker.code.toByte())
            .putInt(trailer, 0x57415931).putInt(trailer + 4, mask)
        return seal(bytes)
    }
    fun reject(bytes: ByteArray) {
        check(runCatching { Sandbox.decodeNativeSlotMirror(bytes) }.isFailure)
        val phases = mutableListOf<ContinentalWriteStep>()
        val result = dir.createContinentalWithReceipt(WorldSlot.TWO, bytes) { phases.add(it) }
        check(result.status == WorldCreationStatus.NOT_CREATED && dir.files(WorldSlot.TWO).vacant)
        check(phases == listOf(ContinentalWriteStep.VALIDATE))
    }
    val fresh = saved(0)
    fun forged(level:Int): ByteArray {
        val copy = fresh.copyOf(fresh.size+28)
        copy[33]='F'.code.toByte()
        fresh.copyInto(copy,trailer+28,trailer)
        ByteBuffer.wrap(copy).putInt(trailer,0x56574631)
        copy.fill(0,trailer+4,trailer+28)
        copy[trailer+27]=level.toByte()
        return seal(copy)
    }
    val custom=forged(-3)
    check(Sandbox.decodeNativeSlotMirror(custom).savedDiscoveryCount==0)
    check(Sandbox.decodeNativeSlotMirror(custom).savedForge==List(24) { if(it==23)-3 else 0 })
    check(Sandbox.decodeNativeSlotMirror(fresh).savedForge==null)
    check(Sandbox.decodeNativeSlotMirror(saved(0,marker='I')).savedForge==List(24) { 0 })
    reject(forged(4))
    reject(forged(-4))
    reject(forged(0))
    reject(seal(custom.copyOf().also { it[trailer] = 0 }))
    reject(seal(custom.copyOf().also { it[33] = 'I'.code.toByte() }))
    reject(seal(fresh.copyOf().also { it[33] = 'F'.code.toByte() }))
    check(!ContinentalSlotSave.sameVerifiedWorld(custom,forged(1)))
    check(!ContinentalSlotSave.sameVerifiedWorld(custom,fresh))
    check(ContinentalSlotSave.sameVerifiedWorld(custom,forged(-3)))
    val phases = mutableListOf<ContinentalWriteStep>()
    check(dir.createContinentalWithReceipt(WorldSlot.ONE, fresh, 5) { phases.add(it) }.status == WorldCreationStatus.CREATED)
    check(phases == ContinentalWriteStep.entries)
    check(dir.open(WorldSlot.ONE).world!!.savedDiscoveryCount == 0)
    check(dir.createContinentalWithReceipt(WorldSlot.TWO, base, 5).status == WorldCreationStatus.NOT_CREATED)
    check(dir.files(WorldSlot.TWO).vacant)
    val across = saved(0x101)
    check(dir.commitCurrent(WorldSlot.ONE, fresh, across))
    check(dir.open(WorldSlot.ONE).world!!.savedDiscoveryCount == 2)
    for (mask in 0..511) {
        val mirror = Sandbox.decodeNativeSlotMirror(saved(mask))
        check(mirror.savedTerrainProfile == 5 && mirror.savedDiscoveryCount == mask.countOneBits())
        check(mirror.encodeOrNull() == null)
    }
    for ((profile, marker) in listOf(1 to '\u0000', 2 to '\u0000', 3 to 'W', 4 to 'C')) {
        val extended = saved(0, profile, marker)
        reject(extended)
        val legacy = seal(extended.copyOf(base.size))
        val old = Sandbox.decodeNativeSlotMirror(legacy)
        check(old.savedTerrainProfile == profile && old.savedDiscoveryCount == null)
        check(!dir.commitCurrent(WorldSlot.ONE, across, legacy))
    }
    reject(saved(1, marker = 'C'))
    reject(saved(1, marker = 'W'))
    reject(saved(1, profile = 6))
    for (mask in listOf(512, -1, Int.MIN_VALUE)) reject(saved(mask))
    for (i in 0..7) reject(seal(fresh.copyOf(base.size + i)))
    reject(seal(fresh.copyOf(fresh.size + 1)))
    reject(seal(fresh.copyOf().also { it[trailer] = 0 }))
    reject(fresh.copyOf().also { it[trailer + 7] = 1 }) // legal mask, stale CRC
    check(dir.files(WorldSlot.ONE).primary.bytes!!.contentEquals(across))
    // Seed 142, real Rust writer after placing the test Surveyor at each site
    // for one tick. Verifies storage interoperability, not route traversal.
    val stream = checkNotNull(ContinentalSlotSave::class.java.getResourceAsStream("/nightfall_unified_142.hex"))
    val fixture = stream.bufferedReader().use { it.readLines().joinToString("") }
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    check(dir.createContinentalWithReceipt(WorldSlot.THREE, fixture, 5).status == WorldCreationStatus.CREATED)
    val opened = dir.open(WorldSlot.THREE)
    val actual = checkNotNull(opened.world)
    check(opened.mayAutosave && actual.seed == 142L && actual.clockTicks == 9L)
    check(actual.savedTerrainProfile == 5 && actual.savedDiscoveryCount == 9 && actual.encodeOrNull() == null)
    check(dir.files(WorldSlot.THREE).primary.bytes!!.contentEquals(fixture))
    check(actual.savedHunts==(1 to 0))
    // Rust begin_continental_versioned on Small, profile 5, seed -716092311,
    // UUID 81020304-0506-0708-090a-0b0c0d0e0f10. Pre-Chime Hard via the
    // same History constructor as runtime_v2::create_country.
    val hard=checkNotNull(ContinentalSlotSave::class.java.getResourceAsStream("/nightfall_hard.hex"))
        .bufferedReader().use { it.readText().trim() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    val mirror=Sandbox.decodeNativeSlotMirror(hard)
    check(mirror.savedHunts==(2 to 0) && mirror.encodeOrNull()==null)
    val off=38+ByteBuffer.wrap(hard).getInt(34)
    for(delta in listOf(4,8,9,10,11,26,27,34,35,36,37,40)) {
        val bad=hard.copyOf()
        bad[off+delta]=(bad[off+delta].toInt() xor 0x40).toByte()
        check(ContinentalSlotSave.verifiedHunts(bad)==null)
    }
    check(actual.savedAffliction==0 && mirror.savedAffliction==0 && Sandbox(-1).savedAffliction==null)
    fun marked(flag:Int,tools:Int=0,bits:Int=0):ByteArray=seal(hard.copyOf().also {
        it[off+37]=flag.toByte()
        it[off+38]=bits.toByte()
        it[off+39]=(bits ushr 8).toByte()
        ByteBuffer.wrap(it).putInt(off+46,tools)
    })
    for(flag in 1..3) {
        val born=marked(128+flag)
        val awakened=marked(128+flag,1)
        for(bytes in listOf(born,awakened)) {
            val label=Sandbox.decodeNativeSlotMirror(bytes)
            check(label.savedAffliction==flag && label.savedHunts==(2 to 0))
            check(label.encodeOrNull()==null)
        }
        check(ContinentalSlotSave.sameVerifiedWorld(born,awakened))
        check(!ContinentalSlotSave.sameVerifiedWorld(hard,born))
        check(!ContinentalSlotSave.sameVerifiedWorld(born,marked(129+flag%3)))
    }
    for(flag in 1..2) {
        check(Sandbox.decodeNativeSlotMirror(marked(flag,1)).savedAffliction==flag)
        check(ContinentalSlotSave.sameVerifiedWorld(hard,marked(flag,1)))
    }
    check(Sandbox.decodeNativeSlotMirror(marked(131,3,1023)).savedHunts==(2 to 10))
    for(bad in listOf(marked(128),marked(132),marked(255),marked(129,2),marked(129,3),
        marked(130,0,1),marked(130,1,64),marked(129,1,128),marked(131,1,256)))reject(bad)
    check(Sandbox(-1).savedHunts==null)
    println("UNIFIED_WAY1_SAVE_PASS WLD1 initial difficulty, identity, victory count and legacy fallback")
}

fun main() {
    val folder = Files.createTempDirectory("overdrive-save-test")
    try {
        checkWaypoints(SlotDirectory(Files.createDirectory(folder.resolve("unified"))))
        checkLeatReadback(SlotDirectory(Files.createDirectory(folder.resolve("leat"))))
        checkVeinReadback(SlotDirectory(Files.createDirectory(folder.resolve("veins"))))
        checkVeinPressure()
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

        // A version bump without a depletion journal is invalid even with both CRCs.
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
        // A stale background save, corrupt next revision or foreign world
        // cannot replace the newly acknowledged generation.
        val next=vpc5.copyOf()
        val payload=ByteBuffer.wrap(next)
        payload.putInt(38+104-4-4,4)
        payload.putInt(38+100,CRC32().apply{update(next,38,100)}.value.toInt())
        payload.putInt(next.size-4,CRC32().apply{update(next,0,next.size-4)}.value.toInt())
        check(dir.commitCurrent(WorldSlot.THREE,vpc5,next))
        check(!dir.commitCurrent(WorldSlot.THREE,vpc5,vpc5))
        check(!dir.commitCurrent(WorldSlot.THREE,next,badInner))
        check(!dir.commitCurrent(WorldSlot.THREE,next,wrapForTest(seed,2,v5Body)))
        check(dir.files(WorldSlot.THREE).primary.bytes!!.contentEquals(next))
        java.nio.file.Files.write(folder.resolve(WorldSlot.THREE.basename),byteArrayOf(1,2))
        check(dir.open(WorldSlot.THREE).state==SlotState.READ_ONLY)
        check(dir.files(WorldSlot.THREE).backup.bytes!!.contentEquals(vpc5))
        println("CONTINENTAL_SLOT_SAVE_PASS (including VPC1+VSPR v5 & negative controls)")
    } finally {
        folder.toFile().deleteRecursively()
    }
}
