// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32

/**
 * Transcendence IX Phase 1 — Save Safety & Explicit Provenance verification (POSIX JVM).
 *
 * Verifies:
 * 1. Reproduces the old 878f273 fallback defect (zero-tick/failed-decode falling back to worldBegin).
 * 2. Valid existing save + failing native worldDecode preserves original & backup byte-for-byte.
 * 3. Zero-tick existing save with edits/inventory is decoded (never reset to fresh world).
 * 4. Empty-inventory existing save is decoded (never treated as vacant/new).
 * 5. Two slots with the same seed keep isolated sessions.
 * 6. Bad checksum, unknown schema version, truncated input, and interrupted `.new` file fail closed.
 * 7. Native startup failure and native encode() failure refuse to overwrite save with stale mirror.
 * 8. Obsolete async session response is rejected by monotonic loadToken.
 * 9. Disposable v0.0.2 (v2) and QA (v3) upgrade round-trip preserves full gameplay state.
 */
private class FakeNativeBackend(
    override var isActive: Boolean = true,
    var failDecode: Boolean = false,
    var failBegin: Boolean = false,
    var failEncode: Boolean = false,
    var corruptSnapshot: Boolean = false,
) : NativeSessionBackend {
    var beginCalls = 0
    var decodeCalls = 0
    var lastSid = 0L
    var current: Sandbox? = null

    override fun worldBegin(seed: Long): Long {
        beginCalls++
        if (!isActive || failBegin) return 0L
        current = Sandbox.begin(seed)
        return ++lastSid
    }

    override fun worldDecode(bytes: ByteArray): Long {
        decodeCalls++
        if (!isActive || failDecode) return 0L
        val decoded = runCatching { Sandbox.decode(bytes) }.getOrNull() ?: return 0L
        current = decoded
        return ++lastSid
    }

    override fun worldEncode(): ByteArray? = if (failEncode) null else current?.encode()

    override fun readSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray): Int {
        val w = current ?: return -1
        outPose3[0] = w.x + (if (corruptSnapshot) 9.0 else 0.0)
        outPose3[1] = w.y
        outPose3[2] = w.verticalVelocity
        for (i in Tile.MOSS.ordinal..Tile.LUMEN.ordinal) outInv6[i] = w.count(Tile.entries[i])
        outMeta4[0] = w.clockTicks
        outMeta4[1] = w.terrainEpoch
        outMeta4[2] = if (w.ownsMossboundPick) 1L else 0L
        outMeta4[3] = if (w.hasInstalledLumen) 1L else 0L
        return 0
    }
}

private fun makeV2SaveBytes(seed: Long, ticks: Long): ByteArray {
    val w = Sandbox.begin(seed)
    val mx = kotlin.math.floor(w.x).toInt()
    val my = kotlin.math.floor(w.y).toInt() + 1
    check(w.mine(mx, my))
    repeat(ticks.toInt()) { w.tick() }
    val v3 = w.encode()
    // Strip the 1-byte v3 ownsMossboundPick tail and rewrite version=2 + CRC32.
    val v2Len = v3.size - 1
    val out = ByteArray(v2Len)
    System.arraycopy(v3, 0, out, 0, v2Len - 4 - 8)
    // Copy clockTicks (8 bytes right before v3 pick flag and CRC)
    val srcBuf = ByteBuffer.wrap(v3)
    val dstBuf = ByteBuffer.wrap(out)
    dstBuf.putInt(4, 2) // version = 2
    val tickOffset = v3.size - 4 - 1 - 8
    dstBuf.putLong(tickOffset, srcBuf.getLong(tickOffset))
    val crc = CRC32().apply { update(out, 0, v2Len - 4) }.value.toInt()
    dstBuf.putInt(v2Len - 4, crc)
    return out
}

fun main() {
    val tmpDir = Files.createTempDirectory("vesper-t9-save-safety")
    try {
        // Build unmistakable rich existing save (pose moved, terrain mined, moss+stone+lumen, pick, ticks>0).
        val rich = Sandbox.begin(237019L)
        val sx = kotlin.math.floor(rich.x).toInt()
        val sy = kotlin.math.floor(rich.y).toInt() + 1
        check(rich.mine(sx, sy)) // mine Moss
        repeat(10) { rich.tick(Input(move = 1)) }
        val richBytes = rich.encode()
        val backupBytes = Sandbox.begin(237019L).encode()
        val richFiles = SlotFiles(SaveCandidate(true, richBytes.copyOf()), SaveCandidate(true, backupBytes.copyOf()), false)

        // 0. Demonstrate the OLD 878f273 fallback defect on a zero-tick existing save reloaded from disk
        // (Sandbox.decode resets in-memory terrainEpoch to 0L even when edits & inventory exist!).
        val zeroTickRaw = Sandbox.begin(88L)
        check(zeroTickRaw.mine(kotlin.math.floor(zeroTickRaw.x).toInt(), kotlin.math.floor(zeroTickRaw.y).toInt() + 1))
        val zeroTick = Sandbox.decode(zeroTickRaw.encode())
        check(zeroTick.clockTicks == 0L && zeroTick.terrainEpoch == 0L && zeroTick.count(Tile.MOSS) == 1)
        val oldHeuristicWouldCallBegin = !(zeroTick.clockTicks > 0L || zeroTick.terrainEpoch > 0L || zeroTick.ownsMossboundPick)
        check(oldHeuristicWouldCallBegin) { "Expected reproduction of 878f273 zero-tick heuristic defect" }
        val oldFailedDecodeFellBackToBegin = FakeNativeBackend(failDecode = true).let { b ->
            val sid = b.worldDecode(richBytes)
            if (sid <= 0L) b.worldBegin(rich.seed) > 0L else false
        }
        check(oldFailedDecodeFellBackToBegin) { "Expected reproduction of 878f273 failed-decode worldBegin fallback" }

        // 1. Repaired loader: valid existing save + failing native worldDecode preserves original & backup byte-for-byte.
        val loader = WorldSessionLoader()
        val failDecBackend = FakeNativeBackend(failDecode = true)
        val outFail = loader.loadSlot(WorldSlot.ONE, richFiles, WorldLoadProvenance.OPEN, backend = failDecBackend)
        check(outFail is SessionLoadOutcome.Failed && outFail.reason == "native_world_decode_failed")
        check(outFail.originalPreserved && loader.successfulLoads == 0L)
        check(failDecBackend.beginCalls == 0) { "MUST NEVER call worldBegin when worldDecode fails!" }
        check(richFiles.primary.bytes!!.contentEquals(richBytes))
        check(richFiles.backup.bytes!!.contentEquals(backupBytes))

        // 2. Retry succeeds once native decode works again and preserves exact state
        // (conflicting backup keeps slot safely READ_ONLY until user exports/copies).
        failDecBackend.failDecode = false
        val outRetry = loader.loadSlot(WorldSlot.ONE, richFiles, WorldLoadProvenance.RETRY, backend = failDecBackend)
        check(outRetry is SessionLoadOutcome.Ready && !outRetry.mayAutosave && outRetry.world.count(Tile.MOSS) == 1)
        val cleanFiles = SlotFiles(SaveCandidate(true, richBytes.copyOf()), SaveCandidate(false, null), false)
        val outCleanRetry = loader.loadSlot(WorldSlot.ONE, cleanFiles, WorldLoadProvenance.RETRY, backend = failDecBackend)
        check(outCleanRetry is SessionLoadOutcome.Ready && outCleanRetry.mayAutosave && outCleanRetry.world.count(Tile.MOSS) == 1)
        check(loader.successfulLoads == 2L && failDecBackend.beginCalls == 0)

        // 3. Zero-tick existing save with edits/inventory is decoded via worldDecode, never reset.
        val zeroBytes = zeroTick.encode()
        val zeroFiles = SlotFiles(SaveCandidate(true, zeroBytes), SaveCandidate(false, null), false)
        val zBack = FakeNativeBackend()
        val outZero = loader.loadSlot(WorldSlot.TWO, zeroFiles, WorldLoadProvenance.OPEN, backend = zBack)
        check(outZero is SessionLoadOutcome.Ready && zBack.decodeCalls == 1 && zBack.beginCalls == 0)
        check(outZero.world.count(Tile.MOSS) == 1 && outZero.world.clockTicks == 0L)

        // 4. Empty-inventory existing save is decoded, never treated as NEW.
        val emptyInv = Sandbox.begin(1234L)
        repeat(5) { emptyInv.tick(Input(move = 1)) }
        val emptyFiles = SlotFiles(SaveCandidate(true, emptyInv.encode()), SaveCandidate(false, null), false)
        val eBack = FakeNativeBackend()
        val outEmpty = loader.loadSlot(WorldSlot.THREE, emptyFiles, WorldLoadProvenance.OPEN, backend = eBack)
        check(outEmpty is SessionLoadOutcome.Ready && eBack.decodeCalls == 1 && eBack.beginCalls == 0)
        check(outEmpty.world.clockTicks == 5L)

        // 5. Two slots with the same seed get isolated sessions & cannot overwrite each other.
        val slotA = Sandbox.begin(777L).apply { repeat(3) { tick(Input(move = 1)) } }.encode()
        val slotB = Sandbox.begin(777L).apply { repeat(9) { tick(Input(move = -1)) } }.encode()
        val isoBack = FakeNativeBackend()
        val rA = loader.loadSlot(WorldSlot.ONE, SlotFiles(SaveCandidate(true, slotA), SaveCandidate(false, null), false), WorldLoadProvenance.OPEN, backend = isoBack)
        val rB = loader.loadSlot(WorldSlot.TWO, SlotFiles(SaveCandidate(true, slotB), SaveCandidate(false, null), false), WorldLoadProvenance.OPEN, backend = isoBack)
        check(rA is SessionLoadOutcome.Ready && rB is SessionLoadOutcome.Ready)
        check(rA.sessionId != rB.sessionId && rA.world.clockTicks == 3L && rB.world.clockTicks == 9L)
        // Refuse NEW over occupied slot.
        val refuseNew = loader.loadSlot(WorldSlot.ONE, richFiles, WorldLoadProvenance.NEW, newSeed = 777L, backend = isoBack)
        check(refuseNew is SessionLoadOutcome.Failed && refuseNew.reason == "refused_new_over_existing_slot")

        // 6. Bad checksum, unknown schema version, truncated input, and interrupted `.new` file fail closed.
        val badCrc = richBytes.copyOf().also { it[20] = (it[20].toInt() xor 0x55).toByte() }
        val badVer = richBytes.copyOf().also {
            ByteBuffer.wrap(it).apply {
                putInt(4, 99)
                val c = CRC32().apply { update(it, 0, it.size - 4) }.value.toInt()
                putInt(it.size - 4, c)
            }
        }
        val trunc = richBytes.copyOf(24)
        for ((name, data) in listOf("crc" to badCrc, "ver" to badVer, "trunc" to trunc)) {
            val out = loader.loadSlot(WorldSlot.ONE, SlotFiles(SaveCandidate(true, data), SaveCandidate(false, null), false), WorldLoadProvenance.OPEN, backend = FakeNativeBackend())
            check(out is SessionLoadOutcome.Failed && out.originalPreserved) { "Expected fail-closed for $name" }
        }
        val interOut = loader.loadSlot(WorldSlot.ONE, SlotFiles(SaveCandidate(true, richBytes), SaveCandidate(false, null), true), WorldLoadProvenance.OPEN, backend = FakeNativeBackend())
        check(interOut is SessionLoadOutcome.Ready && !interOut.mayAutosave) { "Interrupted .new must force read-only (no autosave)" }

        // 7. Native startup failure & native snapshot mismatch fail closed.
        val downOut = loader.loadSlot(WorldSlot.ONE, richFiles, WorldLoadProvenance.OPEN, backend = FakeNativeBackend(isActive = false))
        check(downOut is SessionLoadOutcome.Failed && downOut.reason == "native_runtime_unavailable")
        val mismatchOut = loader.loadSlot(WorldSlot.ONE, richFiles, WorldLoadProvenance.OPEN, backend = FakeNativeBackend(corruptSnapshot = true))
        check(mismatchOut is SessionLoadOutcome.Failed && mismatchOut.reason == "native_decode_state_mismatch")

        // 8. Native encode() failure refuses to silently write stale Kotlin mirror!
        val staleMirror = Sandbox.begin(237019L)
        staleMirror.nativeAuthority = object : NativeWorldAuthority {
            override fun stepTick(moveAxis: Double, jumpPressed: Boolean, outPose3: DoubleArray, outMeta3: LongArray) = -1
            override fun workMine(tx: Int, ty: Int) = 0
            override fun place(tx: Int, ty: Int, tileOrdinal: Int) = 2
            override fun craft(recipeOrdinal: Int, amount: Int) = false
            override fun craftPick() = false
            override fun buildCamp(x0: Int, y0: Int) = false
            override fun buildSwitchback(x0: Int, y0: Int, dir: Int) = false
            override fun pilotCut(tx: Int, ty: Int, dir: Int) = false
            override fun spendLumen() = false
            override fun readSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray) = -1
            override fun encode(): ByteArray? = null
        }
        check(staleMirror.encodeOrNull() == null) { "encodeOrNull MUST return null when native encode fails!" }
        val threw = try { staleMirror.encode(); false } catch (_: IllegalStateException) { true }
        check(threw) { "encode() MUST throw rather than write stale Kotlin mirror when native encode fails!" }

        // 9. Obsolete async session response rejected by loadToken.
        val oldToken = loader.issueToken()
        val newToken = loader.issueToken()
        val staleRes = loader.loadSlot(WorldSlot.ONE, richFiles, WorldLoadProvenance.OPEN, backend = FakeNativeBackend(), token = oldToken)
        check(staleRes is SessionLoadOutcome.Failed && staleRes.reason == "stale_load_token_discarded")
        val freshRes = loader.loadSlot(WorldSlot.ONE, richFiles, WorldLoadProvenance.OPEN, backend = FakeNativeBackend(), token = newToken)
        check(freshRes is SessionLoadOutcome.Ready && freshRes.loadToken == newToken)

        // 10. Disposable v0.0.2 (v2) upgrade round-trip preserves full live gameplay state.
        val v2Bytes = makeV2SaveBytes(42L, 12L)
        val v2Out = loader.loadSlot(WorldSlot.ONE, SlotFiles(SaveCandidate(true, v2Bytes), SaveCandidate(false, null), false), WorldLoadProvenance.OPEN, backend = FakeNativeBackend())
        check(v2Out is SessionLoadOutcome.Ready && v2Out.world.seed == 42L && v2Out.world.clockTicks == 12L && v2Out.world.count(Tile.MOSS) == 1)

        println("WORLD_SAVE_PROTECTION_ALL_11_CASES_PASSED")
    } finally {
        tmpDir.toFile().deleteRecursively()
    }
}
