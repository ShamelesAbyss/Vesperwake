package com.shamelessabyss.vesperwake.core

import java.security.MessageDigest

class PortableExportPreview internal constructor(val source:WorldSlot,val seed:Long,
                                                 val origin:RecoveryCopyOrigin,bytes:ByteArray) {
    private val fingerprint=MessageDigest.getInstance("SHA-256").digest(bytes)
    internal fun matches(other:PortableExportPreview):Boolean =
        source==other.source && seed==other.seed && origin==other.origin &&
            MessageDigest.isEqual(fingerprint,other.fingerprint)
}
sealed interface PortableExportResult {
    class Exported internal constructor(private val envelope:ByteArray):PortableExportResult {
        fun envelopeBytes():ByteArray=envelope.copyOf()
    }
    data object StaleSource:PortableExportResult
    data object NoCommittedSource:PortableExportResult
}

private data class PortableExportPlan(val preview:PortableExportPreview,val bytes:ByteArray)

private fun SlotDirectory.planPortableExport(source:WorldSlot):PortableExportPlan? {
    val evidence=files(source)
    val selection=SaveRecovery.choose(0L,evidence.primary,evidence.backup,evidence.uncommitted)
    val origin=when(selection.mode) {
        SaveMode.NORMAL,SaveMode.CONFLICT->RecoveryCopyOrigin.COMMITTED_PRIMARY
        SaveMode.BACKUP->RecoveryCopyOrigin.COMMITTED_BACKUP
        SaveMode.DAMAGED,SaveMode.INTERRUPTED->return null
    }
    val candidate=if(origin==RecoveryCopyOrigin.COMMITTED_PRIMARY) evidence.primary else evidence.backup
    // NORMAL on an empty slot is a fresh Sandbox, not committed evidence.
    val raw=candidate.bytes?.takeIf { candidate.exists } ?: return null
    if(ContinentalSlotSave.matches(raw)) return null
    return PortableExportPlan(PortableExportPreview(source,selection.world.seed,origin,raw),raw)
}

/** Only a previously reviewed Classic snapshot can be copied. The portable
 * verifier and exclusive publisher enforce exactly the same boundary as import. */
fun SlotDirectory.duplicateClassic(preview:PortableExportPreview,target:WorldSlot):Boolean {
    if(preview.origin!=RecoveryCopyOrigin.COMMITTED_PRIMARY || open(preview.source).state!=SlotState.READY)
        return false
    val export=exportPortable(preview.source,preview) as? PortableExportResult.Exported ?: return false
    val saved=PortableWorldSave.decode(export.envelopeBytes())
    return importPortable(target,saved).status==PortableImportStatus.IMPORTED
}

/** Inspect only; disclose the origin before the user approves export. */
fun SlotDirectory.previewPortableExport(source:WorldSlot):PortableExportPreview? = planPortableExport(source)?.preview

/** Use on the save lane; re-read bounded evidence before returning a detached memory envelope. */
fun SlotDirectory.exportPortable(source:WorldSlot,confirmed:PortableExportPreview):PortableExportResult {
    if(confirmed.source!=source) return PortableExportResult.StaleSource
    val latest=planPortableExport(source) ?: return PortableExportResult.NoCommittedSource
    if(!latest.preview.matches(confirmed)) return PortableExportResult.StaleSource
    return PortableExportResult.Exported(PortableWorldSave.encode(latest.bytes))
}
