package com.shamelessabyss.vesperwake.core

import java.security.MessageDigest

/** Stable storage key. Neither user-entered labels nor preference text become paths. */
class WorldSlot private constructor(val number:Int) {
    val displayName=if(number==0) "Original world" else "World $number"
    val basename=if(number==0) "vesperwake-world-v1.bin" else "vesperwake-world-slot-$number.bin"
    val name=legacyNames.getOrNull(number) ?: "SLOT_$number"
    override fun equals(other:Any?)=other is WorldSlot && number==other.number
    override fun hashCode()=number
    override fun toString()=name

    companion object {
        private val legacyNames=listOf("LEGACY","ONE","TWO","THREE","FOUR","FIVE","SIX")
        /** The original picker positions. Use SlotDirectory.slots() to discover all expeditions. */
        val entries=legacyNames.indices.map(::WorldSlot)
        val LEGACY=entries[0]
        val ONE=entries[1]
        val TWO=entries[2]
        val THREE=entries[3]
        val FOUR=entries[4]
        val FIVE=entries[5]
        val SIX=entries[6]

        fun numbered(n:Int):WorldSlot {
            require(n>0)
            return entries.getOrNull(n) ?: WorldSlot(n)
        }

        fun remembered(name:String?):WorldSlot? {
            entries.firstOrNull { it.name==name }?.let { return it }
            val n=name?.removePrefix("SLOT_")?.toIntOrNull() ?: return null
            return if(n>=entries.size && name=="SLOT_$n") numbered(n) else null
        }

        private val filename=Regex("""vesperwake-world-slot-([1-9][0-9]{0,9})\.bin(?:\.(?:bak|new|verified))?""")
        internal fun discover(file:String):WorldSlot? =
            filename.matchEntire(file)?.groupValues?.get(1)?.toIntOrNull()?.let(::numbered)
    }
}
enum class SlotState { VACANT, READY, READ_ONLY, DAMAGED, INTERRUPTED }
data class SlotFiles(val primary:SaveCandidate,val backup:SaveCandidate,val uncommitted:Boolean) {
    val vacant get()=!primary.exists && !backup.exists && !uncommitted
}
data class SlotOpening(val slot:WorldSlot,val state:SlotState,val seed:Long?,val world:Sandbox?,val notice:String?) {
    val mayAutosave get()=state==SlotState.READY
}

enum class RecoveredSlotCopy { COPIED, REFUSED_DESTINATION, NO_RECOVERABLE_SOURCE, STALE_SOURCE, NOT_PUBLISHED }
enum class RecoveryCopyOrigin { COMMITTED_PRIMARY, COMMITTED_BACKUP }
class RecoveryCopyPreview internal constructor(val source:WorldSlot,val seed:Long,val origin:RecoveryCopyOrigin,bytes:ByteArray) {
    private val fingerprint=MessageDigest.getInstance("SHA-256").digest(bytes)
    internal fun matches(other:RecoveryCopyPreview):Boolean=source==other.source && seed==other.seed && origin==other.origin &&
        MessageDigest.isEqual(fingerprint,other.fingerprint)
}
internal class RecoveryCopyPlan(val preview:RecoveryCopyPreview,val bytes:ByteArray)

object WorldSlots {
    /** ASCII signed decimal and exact signed 64-bit bounds. User text is never a filename. */
    fun parseSeed(input:String):Long? {
        if(input.isEmpty() || input.length>20) return null
        val i=if(input[0]=='-' || input[0]=='+') 1 else 0
        if(i==input.length || (i until input.length).any { input[it] !in '0'..'9' }) return null
        return input.toLongOrNull()
    }
    fun inspect(slot:WorldSlot,files:SlotFiles):SlotOpening {
        if(files.vacant) return SlotOpening(slot,SlotState.VACANT,null,null,null)
        val decision=SaveRecovery.choose(0L,files.primary,files.backup,files.uncommitted)
        return when(decision.mode) {
            SaveMode.NORMAL -> if(files.uncommitted)
                SlotOpening(slot,SlotState.READ_ONLY,decision.world.seed,decision.world,"Uncommitted file preserved. Saving paused.")
              else SlotOpening(slot,SlotState.READY,decision.world.seed,decision.world,null)
            SaveMode.CONFLICT,SaveMode.BACKUP -> SlotOpening(slot,SlotState.READ_ONLY,decision.world.seed,decision.world,decision.mode.notice)
            SaveMode.DAMAGED -> SlotOpening(slot,SlotState.DAMAGED,null,null,decision.mode.notice)
            SaveMode.INTERRUPTED -> SlotOpening(slot,SlotState.INTERRUPTED,null,null,decision.mode.notice)
        }
    }
    /** Derived from the same read-only recovery preference as opening the source. */
    internal fun planRecoveryCopy(source:WorldSlot,files:SlotFiles):RecoveryCopyPlan? {
        val selection=SaveRecovery.choose(0L,files.primary,files.backup,files.uncommitted)
        val origin=when(selection.mode) {
            SaveMode.BACKUP -> RecoveryCopyOrigin.COMMITTED_BACKUP
            SaveMode.CONFLICT -> RecoveryCopyOrigin.COMMITTED_PRIMARY
            SaveMode.NORMAL -> if(files.uncommitted) RecoveryCopyOrigin.COMMITTED_PRIMARY else return null
            else -> return null
        }
        val bytes=when(origin) {
            RecoveryCopyOrigin.COMMITTED_PRIMARY -> files.primary.bytes
            RecoveryCopyOrigin.COMMITTED_BACKUP -> files.backup.bytes
        } ?: return null
        if (ContinentalSlotSave.matches(bytes)) return null
        val exact=bytes.copyOf()
        return RecoveryCopyPlan(RecoveryCopyPreview(source,selection.world.seed,origin,exact),exact)
    }

    /**
     * Open a same-slot recovery candidate read-only; this is not permission to
     * clone a Continental identity or replace the original on disk.
     */
    internal fun recoveryOpenBytes(source:WorldSlot, files:SlotFiles):ByteArray? {
        val primary = files.primary.bytes?.takeIf { files.primary.exists }
        val backup = files.backup.bytes?.takeIf { files.backup.exists }
        val primaryIsContinental = primary?.let(ContinentalSlotSave::matches) == true
        val backupIsContinental = backup?.let(ContinentalSlotSave::matches) == true
        if (!primaryIsContinental && !backupIsContinental) return planRecoveryCopy(source,files)?.bytes
        if (backup == null || !backupIsContinental ||
            runCatching { Sandbox.decodeNativeSlotMirror(backup) }.isFailure) return null
        if (primary != null && runCatching { Sandbox.decodeNativeSlotMirror(primary) }.isSuccess) {
            if (!primaryIsContinental || !ContinentalSlotSave.sameVerifiedWorld(primary, backup)) return null
        }
        return backup.copyOf()
    }

    fun draft(slot:WorldSlot,files:SlotFiles,input:String):Sandbox? =
        if(slot==WorldSlot.LEGACY || !files.vacant) null else parseSeed(input)?.let(Sandbox::begin)
}
