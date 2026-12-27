package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** Observed boundaries on the ordered writer. There are no elapsed-time milestones. */
enum class ContinentalWriteStep { VALIDATE, PUBLISH, REOPEN }
enum class WorldCreationStatus { CREATED, NOT_CREATED }
data class WorldCreation(val status:WorldCreationStatus,val opening:SlotOpening)

enum class PortableImportStatus { IMPORTED, REFUSED_DESTINATION, CANCELED, INTERRUPTED, NOT_PUBLISHED }
data class PortableImport(val status:PortableImportStatus,val slotState:SlotState,val seed:Long?)

/** All callers use the one simulation/storage lane and app-private directory. */
class SlotDirectory(private val root:Path) {
    /** Directory evidence is authoritative, including incomplete and backup-only saves.
     * Never allocate a range based on the largest filename present. */
    fun slots():List<WorldSlot> {
        val taken=sortedSetOf<Int>()
        Files.newDirectoryStream(root).use { names ->
            for(path in names) WorldSlot.discover(path.fileName.toString())?.let { taken.add(it.number) }
        }
        var spare=1
        while(spare in taken) spare++
        return WorldSlot.entries + (taken + spare).filter { it>=WorldSlot.entries.size }
            .sorted().map(WorldSlot::numbered)
    }

    fun vacantSlots(exclude:WorldSlot?=null):List<WorldSlot> = slots().filter {
        it!=WorldSlot.LEGACY && it!=exclude && !exists(base(it)) && !exists(previous(it)) &&
            !exists(lastGood(it)) && !exists(staged(it))
    }

    fun storageBytes(slot:WorldSlot):Long = listOf(base(slot),previous(slot),lastGood(slot),staged(slot))
        .filter { Files.isRegularFile(it,LinkOption.NOFOLLOW_LINKS) }.sumOf { Files.size(it) }

    private fun base(slot:WorldSlot)=root.resolve(slot.basename)
    private fun staged(slot:WorldSlot)=root.resolve(slot.basename+".new")
    private fun previous(slot:WorldSlot)=root.resolve(slot.basename+".bak")
    private fun exists(path:Path)=!Files.notExists(path,LinkOption.NOFOLLOW_LINKS)
    private fun candidate(path:Path):SaveCandidate {
        if(!exists(path)) return SaveCandidate(false,null)
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) return SaveCandidate(true,null)
        val bytes=try {
            Files.newInputStream(path).use { source ->
                val length=Files.size(path)
                if(length !in 0L..ContinentalSlotSave.MAX_BYTES.toLong()) return SaveCandidate(true,null)
                val bound=ByteArray(length.toInt())
                var used=0
                while(used<bound.size) {
                    val n=source.read(bound,used,bound.size-used)
                    if(n<=0) break
                    used+=n
                }
                if (used!=bound.size || source.read()!=-1 ||
                    (used > Sandbox.MAX_SAVE_LENGTH && !ContinentalSlotSave.matches(bound))) null
                else bound
            }
        } catch(_:Exception) { null }
        return SaveCandidate(true,bytes)
    }
    // The platform's .bak remains recovery evidence, never our rotating copy.
    // A good primary always wins. A missing or unreadable primary can offer the
    // previous verified generation read-only without ever replacing the damaged file.
    private fun lastGood(slot:WorldSlot)=root.resolve(slot.basename+".verified")
    fun files(slot:WorldSlot):SlotFiles {
        val primary=candidate(base(slot))
        var backup=candidate(previous(slot))
        if(!backup.exists && exists(lastGood(slot)) &&
            primary.bytes?.let{runCatching{Sandbox.decodeNativeSlotMirror(it)}.isSuccess}!=true){
            backup=candidate(lastGood(slot))
        }
        return SlotFiles(primary,backup,exists(staged(slot)))
    }

    /** Only for a structurally valid ordinary Continental save that native refused.
     * Do not expose .verified to ordinary opens, library previews or copy/export. */
    internal fun verifiedAfterRejection(slot:WorldSlot, files:SlotFiles):SlotFiles? {
        val primary=files.primary.bytes ?: return null
        if(!files.primary.exists || files.backup.exists || files.uncommitted ||
            !ContinentalSlotSave.matches(primary)) return null
        return try {
            if(exists(previous(slot)) || exists(staged(slot)) ||
                candidate(base(slot)).bytes?.contentEquals(primary)!=true) return null
            val backup=candidate(lastGood(slot))
            val prior=backup.bytes ?: return null
            if(!ContinentalSlotSave.matches(prior) || primary.contentEquals(prior)) return null
            for(bytes in listOf(primary,prior)){
                val inner=ContinentalSlotSave.innerSnapshot(bytes,recovery=true)
                if(bytes===primary && ByteBuffer.wrap(inner).getInt(4) !in 4..6)return null
            }
            val current=Sandbox.decodeNativeSlotMirror(primary)
            val older=Sandbox.decodeNativeSlotMirror(prior)
            if(older.clockTicks>current.clockTicks ||
                !ContinentalSlotSave.sameVerifiedWorld(primary,prior)) return null
            files.copy(backup=backup)
        } catch(_:Exception) { null }
    }

    /** Called on WorldLane only. An older Field cannot overwrite a successor,
     * even when both sessions used the same seed and native session counter. */
    fun commitCurrent(slot:WorldSlot,expected:ByteArray?,snapshot:ByteArray):Boolean {
        fun valid(bytes:ByteArray)=Sandbox.decodeNativeSlotMirror(bytes)
        fun unchanged():Boolean{
            if(exists(previous(slot)) || exists(staged(slot)))return false
            if(expected==null)return slot==WorldSlot.LEGACY && !exists(base(slot)) && !exists(lastGood(slot))
            return candidate(base(slot)).bytes?.contentEquals(expected)==true
        }
        fun replace(path:Path,bytes:ByteArray) {
            val tmp=Files.createTempFile(root,".vesper-", ".pending")
            try {
                FileChannel.open(tmp,StandardOpenOption.WRITE).use{out->
                    val data=ByteBuffer.wrap(bytes)
                    while(data.hasRemaining())check(out.write(data)>0)
                    out.force(true)
                }
                check(candidate(tmp).bytes?.contentEquals(bytes)==true && unchanged())
                Files.move(tmp,path,java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                check(candidate(path).bytes?.contentEquals(bytes)==true)
            }finally{Files.deleteIfExists(tmp)}
        }
        return runCatching {
            require(snapshot.size<=ContinentalSlotSave.MAX_BYTES && unchanged())
            val world=valid(snapshot)
            if(expected!=null){
                require(valid(expected).seed==world.seed)
                val continental=ContinentalSlotSave.matches(expected)
                require(continental==ContinentalSlotSave.matches(snapshot))
                require(!continental || ContinentalSlotSave.sameVerifiedWorld(expected,snapshot))
                if(expected.contentEquals(snapshot))return true
                replace(lastGood(slot),expected)
            }
            replace(base(slot),snapshot)
            true
        }.getOrDefault(false)
    }
    fun open(slot:WorldSlot)=WorldSlots.inspect(slot,files(slot))

    private fun writeNew(path:Path,bytes:ByteArray) {
        FileChannel.open(path,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use { output ->
            val data=ByteBuffer.wrap(bytes)
            while(data.hasRemaining()) check(output.write(data)>0)
            output.force(true)
        }
    }

    /** Reserve names exclusively. A partial primary is never treated as a valid publication. */
    private fun publish(slot:WorldSlot,bytes:ByteArray,canceled:()->Boolean={false}):Boolean {
        val staged=staged(slot)
        try {
            writeNew(staged,bytes)
            if(candidate(staged).bytes?.contentEquals(bytes)!=true || exists(previous(slot)) || canceled()) return false
            // Android app data does not permit hard links. Never rename over, truncate or overwrite
            // an existing name. Keep the independent staged bytes until primary readback succeeds.
            writeNew(base(slot),bytes)
            if(candidate(base(slot)).bytes?.contentEquals(bytes)!=true || canceled()) return false
            Files.delete(staged)
            return true
        } catch(_:Exception) {
            // If creation or cleanup was interrupted, report candidate evidence as-is.
            return false
        }
    }

    /** Keep the returned opening for inspection, not as proof we created it. */
    fun create(slot:WorldSlot,seed:String):SlotOpening=createWithReceipt(slot,seed).opening
    /** Publish only previously encoded native bytes into a confirmed vacant nonlegacy slot. */
    fun createContinentalWithReceipt(
        slot: WorldSlot,
        nativeBytes: ByteArray,
        expectedProfile: Int? = null,
        onStep: (ContinentalWriteStep) -> Unit = {}
    ): WorldCreation {
        onStep(ContinentalWriteStep.VALIDATE)
        if (slot == WorldSlot.LEGACY || !files(slot).vacant ||
            !ContinentalSlotSave.matches(nativeBytes) || nativeBytes.size > ContinentalSlotSave.MAX_BYTES) {
            return WorldCreation(WorldCreationStatus.NOT_CREATED, open(slot))
        }
        val bytes = nativeBytes.copyOf()
        val decoded = runCatching { Sandbox.decodeNativeSlotMirror(bytes) }.getOrNull()
        if (decoded == null || expectedProfile != null && decoded.savedTerrainProfile != expectedProfile) {
            return WorldCreation(WorldCreationStatus.NOT_CREATED, open(slot))
        }
        onStep(ContinentalWriteStep.PUBLISH)
        val created = publish(slot, bytes)
        onStep(ContinentalWriteStep.REOPEN)
        val evidence = files(slot)
        val opening = WorldSlots.inspect(slot, evidence)
        val verified = created && opening.mayAutosave && !evidence.uncommitted &&
            !evidence.backup.exists && evidence.primary.bytes?.contentEquals(bytes) == true
        return WorldCreation(if (verified) WorldCreationStatus.CREATED else WorldCreationStatus.NOT_CREATED, opening)
    }


    fun createWithReceipt(slot:WorldSlot,seed:String):WorldCreation {
        val planned=WorldSlots.draft(slot,files(slot),seed)
            ?: return WorldCreation(WorldCreationStatus.NOT_CREATED,open(slot))
        val bytes=planned.encode()
        val created=publish(slot,bytes)
        val observed=open(slot)
        val verified=created && observed.mayAutosave && observed.world?.encode()?.contentEquals(bytes)==true
        return WorldCreation(if(verified) WorldCreationStatus.CREATED else WorldCreationStatus.NOT_CREATED,observed)
    }

    /**
     * Continue from known committed data in a different empty slot. The original is never
     * edited, and an uncommitted file is never treated as evidence of a committed save.
     * Callers must present which source this operation will copy before invoking it.
     */
    fun previewRecoveryCopy(source:WorldSlot):RecoveryCopyPreview?=WorldSlots.planRecoveryCopy(source,files(source))?.preview

    fun copyRecovered(source:WorldSlot,target:WorldSlot,confirmed:RecoveryCopyPreview):RecoveredSlotCopy {
        if(source==target || target==WorldSlot.LEGACY) return RecoveredSlotCopy.REFUSED_DESTINATION
        if(!files(target).vacant) return RecoveredSlotCopy.REFUSED_DESTINATION
        val evidence=files(source)
        val plan=WorldSlots.planRecoveryCopy(source,evidence) ?: return RecoveredSlotCopy.NO_RECOVERABLE_SOURCE
        if(!plan.preview.matches(confirmed)) return RecoveredSlotCopy.STALE_SOURCE
        publish(target,plan.bytes)
        val observed=files(target)
        return if(observed.primary.bytes?.contentEquals(plan.bytes)==true &&
            WorldSlots.inspect(target,observed).mayAutosave) RecoveredSlotCopy.COPIED
        else RecoveredSlotCopy.NOT_PUBLISHED
    }

    /** Copy to a vacant, nonlegacy slot without activating it. The cancellation probe must be side-effect free. */
    fun importPortable(target:WorldSlot,verified:PortableWorldSave.Verified,
                       canceled:()->Boolean={false}):PortableImport {
        val initial=files(target)
        if(target==WorldSlot.LEGACY || !initial.vacant) {
            val observed=WorldSlots.inspect(target,initial)
            return PortableImport(PortableImportStatus.REFUSED_DESTINATION,observed.state,observed.seed)
        }
        if(canceled()) return PortableImport(PortableImportStatus.CANCELED,SlotState.VACANT,null)
        val bytes=verified.originalBytes()
        val published=publish(target,bytes,canceled)
        val evidence=files(target)
        val observed=WorldSlots.inspect(target,evidence)
        val status=when {
            published && observed.mayAutosave && !evidence.uncommitted && !evidence.backup.exists &&
                evidence.primary.bytes?.contentEquals(bytes)==true -> PortableImportStatus.IMPORTED
            !evidence.vacant -> PortableImportStatus.INTERRUPTED
            else -> PortableImportStatus.NOT_PUBLISHED
        }
        return PortableImport(status,observed.state,observed.seed)
    }
}
