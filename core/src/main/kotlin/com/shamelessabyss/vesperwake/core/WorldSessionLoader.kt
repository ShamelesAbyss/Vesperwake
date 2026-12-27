// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/** Explicit intent behind a world-session load. Only NEW on a confirmed vacant slot may call worldBegin. */
enum class WorldLoadProvenance { NEW, OPEN, IMPORT, RESTORE, RETRY }

/** Minimal abstraction over the authoritative native Rust world session lifecycle. */
interface NativeSessionBackend {
    val isActive: Boolean
    fun worldBegin(seed: Long): Long
    fun worldDecode(bytes: ByteArray): Long
    fun worldEncode(): ByteArray?
    fun readSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray): Int
}

sealed interface SessionLoadOutcome {
    data class Ready(
        val world: Sandbox,
        val sessionId: Long,
        val slot: WorldSlot,
        val provenance: WorldLoadProvenance,
        val loadToken: Long,
        val mayAutosave: Boolean,
        val notice: String?,
    ) : SessionLoadOutcome

    data class Failed(
        val slot: WorldSlot,
        val provenance: WorldLoadProvenance,
        val loadToken: Long,
        val reason: String,
        val originalPreserved: Boolean,
        val recoverableBackup: Boolean,
        val notice: String,
    ) : SessionLoadOutcome
}

/**
 * Fail-closed world-session binder enforcing explicit provenance and zero silent fallback.
 *
 * Guarantees:
 * - Only `WorldLoadProvenance.NEW` on a confirmed `SlotState.VACANT` slot may call `worldBegin`.
 * - Existing saves (`OPEN`, `IMPORT`, `RESTORE`, `RETRY`) ALWAYS pass exact raw bytes to
 *   `worldDecode`, even when `clockTicks == 0`, `terrainEpoch == 0`, or inventory is empty.
 * - Any native startup failure, decode failure, corruption, truncation, unknown schema, or
 *   round-trip validation mismatch returns `Failed`, disables autosave, and leaves original
 *   and backup files untouched.
 * - Monotonic `loadToken` rejects late asynchronous completions from superseded sessions.
 */
class WorldSessionLoader(private val nextToken: AtomicLong = AtomicLong(0L)) {
    @Volatile var currentLoadToken: Long = 0L
        private set
    @Volatile var successfulLoads: Long = 0L
        private set

    fun issueToken(): Long = nextToken.incrementAndGet().also { currentLoadToken = it }

    fun isTokenCurrent(token: Long): Boolean = token != 0L && token == currentLoadToken

    private data class VerifiedOffer(
        val slot: WorldSlot, val token: Long, val primary: ByteArray, val backup: ByteArray,
    )
    private var verifiedOffer: VerifiedOffer? = null

    /** Ordered world lane. A native rejection may reveal a previous generation, but
     * only a separate, explicit RESTORE can decode it. Never promote it to primary. */
    fun loadStoredSlot(
        directory: SlotDirectory,
        slot: WorldSlot,
        files: SlotFiles,
        provenance: WorldLoadProvenance,
        newSeed: Long? = null,
        backend: NativeSessionBackend?,
    ): SessionLoadOutcome {
        val offer = verifiedOffer
        verifiedOffer = null
        if (provenance == WorldLoadProvenance.RESTORE && offer != null) {
            val evidence = directory.verifiedAfterRejection(slot, files)
            val primary = evidence?.primary?.bytes
            val backup = evidence?.backup?.bytes
            if (offer.slot != slot || !isTokenCurrent(offer.token) || primary == null || backup == null ||
                !offer.primary.contentEquals(sha256(primary)) || !offer.backup.contentEquals(sha256(backup))) {
                return SessionLoadOutcome.Failed(slot, provenance, issueToken(), "verified_offer_changed",
                    true, false, "The save or backup changed. Retry the original world. No files were changed.")
            }
            // Keep the normal owner, native snapshot and read-only checks. Any
            // failure consumes this offer. Retry starts with the original again.
            val result = loadSlot(slot, evidence, provenance, backend = backend)
            return if (result is SessionLoadOutcome.Failed) result.copy(recoverableBackup = false) else result
        }
        val result = loadSlot(slot, files, provenance, newSeed, backend)
        if (result !is SessionLoadOutcome.Failed || result.reason != "native_world_decode_failed" ||
            result.recoverableBackup || !isTokenCurrent(result.loadToken) ||
            (provenance != WorldLoadProvenance.OPEN && provenance != WorldLoadProvenance.RETRY)) return result
        val evidence = directory.verifiedAfterRejection(slot, files) ?: return result
        val primary = evidence.primary.bytes ?: return result
        val backup = evidence.backup.bytes ?: return result
        verifiedOffer = VerifiedOffer(slot, result.loadToken, sha256(primary), sha256(backup))
        return result.copy(recoverableBackup = true,
            notice = "The latest world could not open. You can try an earlier save read-only. No files were changed.")
    }

    fun loadSlot(
        slot: WorldSlot,
        files: SlotFiles,
        provenance: WorldLoadProvenance,
        newSeed: Long? = null,
        backend: NativeSessionBackend?,
        token: Long = issueToken(),
    ): SessionLoadOutcome {
        val backupRecoverable = try {
            WorldSlots.recoveryOpenBytes(slot, files) != null
        } catch (_: Exception) {
            false
        }
        val hasExistingData = !files.vacant

        // Strict provenance guard: never initialize a brand-new world over an occupied/damaged slot.
        if (provenance == WorldLoadProvenance.NEW) {
            if (hasExistingData) {
                return SessionLoadOutcome.Failed(
                    slot = slot,
                    provenance = provenance,
                    loadToken = token,
                    reason = "refused_new_over_existing_slot",
                    originalPreserved = true,
                    recoverableBackup = backupRecoverable,
                    notice = "Existing save preserved. Refusing to create a new world over occupied slot.",
                )
            }
            val seed = newSeed ?: return SessionLoadOutcome.Failed(
                slot = slot,
                provenance = provenance,
                loadToken = token,
                reason = "missing_seed_for_new_world",
                originalPreserved = true,
                recoverableBackup = false,
                notice = "Missing seed for new world creation.",
            )
            if (backend == null || !backend.isActive) {
                return SessionLoadOutcome.Failed(
                    slot = slot,
                    provenance = provenance,
                    loadToken = token,
                    reason = "native_runtime_unavailable",
                    originalPreserved = true,
                    recoverableBackup = false,
                    notice = "Native engine unavailable. World creation halted safely.",
                )
            }
            val sid = backend.worldBegin(seed)
            if (sid <= 0L) {
                return SessionLoadOutcome.Failed(
                    slot = slot,
                    provenance = provenance,
                    loadToken = token,
                    reason = "native_world_begin_failed",
                    originalPreserved = true,
                    recoverableBackup = false,
                    notice = "Native world initialization failed. Diagnostics remain available.",
                )
            }
            val created = Sandbox.begin(seed)
            if (!isTokenCurrent(token)) {
                return staleOutcome(slot, provenance, token, backupRecoverable)
            }
            successfulLoads++
            return SessionLoadOutcome.Ready(
                world = created,
                sessionId = sid,
                slot = slot,
                provenance = provenance,
                loadToken = token,
                mayAutosave = true,
                notice = null,
            )
        }

        // For OPEN / IMPORT / RESTORE / RETRY: inspect files explicitly and never fall back to worldBegin.
        val opening = WorldSlots.inspect(slot, files)
        val rawBytes: ByteArray? = when (provenance) {
            WorldLoadProvenance.RESTORE -> WorldSlots.recoveryOpenBytes(slot, files)
            else -> when (opening.state) {
                SlotState.READY -> files.primary.bytes
                SlotState.READ_ONLY -> files.primary.bytes?.takeIf { runCatching { Sandbox.decodeNativeSlotMirror(it) }.isSuccess }
                    ?: files.backup.bytes?.takeIf { !ContinentalSlotSave.matches(it) &&
                        files.primary.bytes?.let(ContinentalSlotSave::matches) != true &&
                        runCatching { Sandbox.decodeNativeSlotMirror(it) }.isSuccess }
                SlotState.VACANT, SlotState.DAMAGED, SlotState.INTERRUPTED -> null
            }
        }
        val tempWorld = rawBytes?.let { runCatching { Sandbox.decodeNativeSlotMirror(it) }.getOrNull() }
        if (opening.state == SlotState.VACANT || rawBytes == null || tempWorld == null) {
            val reason = when (opening.state) {
                SlotState.VACANT -> "slot_vacant"
                SlotState.INTERRUPTED -> "interrupted_save_preserved"
                SlotState.DAMAGED -> "damaged_save_preserved"
                else -> "no_valid_save_bytes"
            }
            return SessionLoadOutcome.Failed(
                slot = slot,
                provenance = provenance,
                loadToken = token,
                reason = reason,
                originalPreserved = hasExistingData,
                recoverableBackup = backupRecoverable,
                notice = if (provenance != WorldLoadProvenance.RESTORE && rawBytes == null && backupRecoverable &&
                    files.backup.bytes?.let(ContinentalSlotSave::matches) == true)
                    "A Continental backup is available. Open it read-only without changing the original."
                    else opening.notice ?: "Original save preserved. Could not open world cleanly.",
            )
        }

        if (backend == null || !backend.isActive) {
            return SessionLoadOutcome.Failed(
                slot = slot,
                provenance = provenance,
                loadToken = token,
                reason = "native_runtime_unavailable",
                originalPreserved = true,
                recoverableBackup = backupRecoverable,
                notice = "Native engine unavailable. Original save preserved; retry when ready.",
            )
        }

        // Always pass the exact raw saved bytes to native worldDecode (no heuristic clock/pick checks!).
        val exactBytes = rawBytes.copyOf()
        val sid = backend.worldDecode(exactBytes)
        if (sid <= 0L) {
            return SessionLoadOutcome.Failed(
                slot = slot,
                provenance = provenance,
                loadToken = token,
                reason = "native_world_decode_failed",
                originalPreserved = true,
                recoverableBackup = backupRecoverable,
                notice = "Failed to load saved world into native engine. Original save and backup were preserved untouched.",
            )
        }

        // Validate temporary decoded native snapshot BEFORE publishing the session.
        val pose = DoubleArray(3)
        val inv = IntArray(6)
        val meta = LongArray(4)
        if (backend.readSnapshot(pose, inv, meta) != 0) {
            return SessionLoadOutcome.Failed(
                slot = slot,
                provenance = provenance,
                loadToken = token,
                reason = "native_snapshot_validation_failed",
                originalPreserved = true,
                recoverableBackup = backupRecoverable,
                notice = "Native world snapshot validation failed. Original save preserved untouched.",
            )
        }
        val seedMatch = meta[0] == tempWorld.clockTicks
        val invMatch = (Tile.MOSS.ordinal..Tile.LUMEN.ordinal).all { inv[it] == tempWorld.count(Tile.entries[it]) }
        val poseMatch = kotlin.math.abs(pose[0] - tempWorld.x) <= 1e-9 && kotlin.math.abs(pose[1] - tempWorld.y) <= 1e-9
        if (!seedMatch || !invMatch || !poseMatch) {
            return SessionLoadOutcome.Failed(
                slot = slot,
                provenance = provenance,
                loadToken = token,
                reason = "native_decode_state_mismatch",
                originalPreserved = true,
                recoverableBackup = backupRecoverable,
                notice = "Decoded native world did not match saved state. Original save preserved untouched.",
            )
        }

        if (!isTokenCurrent(token)) {
            return staleOutcome(slot, provenance, token, backupRecoverable)
        }

        successfulLoads++
        return SessionLoadOutcome.Ready(
            world = tempWorld,
            sessionId = sid,
            slot = slot,
            provenance = provenance,
            loadToken = token,
            mayAutosave = opening.mayAutosave && provenance != WorldLoadProvenance.RESTORE,
            notice = if (provenance == WorldLoadProvenance.RESTORE && ContinentalSlotSave.matches(exactBytes))
                "Opened the Continental backup read-only. Original files preserved." else opening.notice,
        )
    }

    private fun staleOutcome(
        slot: WorldSlot,
        provenance: WorldLoadProvenance,
        token: Long,
        backupRecoverable: Boolean,
    ) = SessionLoadOutcome.Failed(
        slot = slot,
        provenance = provenance,
        loadToken = token,
        reason = "stale_load_token_discarded",
        originalPreserved = true,
        recoverableBackup = backupRecoverable,
        notice = "Ignored outdated session load response.",
    )

    companion object {
        fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
    }
}
