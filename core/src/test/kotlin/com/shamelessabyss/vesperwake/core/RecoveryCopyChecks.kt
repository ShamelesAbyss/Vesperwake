package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32

fun checkRecoveryCopies() {
    val dir=Files.createTempDirectory("vesper-recovery-branch")
    val slots=SlotDirectory(dir)
    val source=WorldSlot.ONE
    val target=WorldSlot.TWO
    val a=dir.resolve(source.basename)
    val bak=dir.resolve(source.basename+".bak")
    val pending=dir.resolve(source.basename+".new")
    val destination=dir.resolve(target.basename)
    val uncommittedTarget=dir.resolve(target.basename+".new")
    val targetBackup=dir.resolve(target.basename+".bak")
    val other=WorldSlot.THREE
    val otherPrimary=dir.resolve(other.basename)
    val otherBackup=dir.resolve(other.basename+".bak")
    val original=Sandbox.begin(-19).also { repeat(40){_->it.tick()} }.encode()
    // An original legacy-format payload, not a serialised approximation of the opened Sandbox.
    val oldest=original.copyOf(original.size-9)
    val header=ByteBuffer.wrap(oldest)
    header.putInt(4,1)
    header.putInt(oldest.size-4,CRC32().apply { update(oldest,0,oldest.size-4) }.value.toInt())
    check(Sandbox.decode(oldest).seed==-19L)
    val divergent=Sandbox.begin(42).encode()
    val damage=original.copyOf().apply { this[16]=(this[16].toInt() xor 9).toByte() }
    val standin=RecoveryCopyPreview(source,-19,RecoveryCopyOrigin.COMMITTED_PRIMARY,original)
    fun copy(destination:WorldSlot=target,preview:RecoveryCopyPreview=slots.previewRecoveryCopy(source)?:standin)=
        slots.copyRecovered(source,destination,preview)
    try {
        check(copy()==RecoveredSlotCopy.NO_RECOVERABLE_SOURCE)
        check(copy(source)==RecoveredSlotCopy.REFUSED_DESTINATION)
        check(copy(WorldSlot.LEGACY)==RecoveredSlotCopy.REFUSED_DESTINATION)
        Files.write(pending,divergent)
        check(copy()==RecoveredSlotCopy.NO_RECOVERABLE_SOURCE)
        check(Files.notExists(destination) && Files.readAllBytes(pending).contentEquals(divergent))
        Files.delete(pending)

        Files.write(a,original)
        check(copy()==RecoveredSlotCopy.NO_RECOVERABLE_SOURCE)
        Files.write(pending,divergent)
        val primaryPlan=checkNotNull(slots.previewRecoveryCopy(source))
        check(primaryPlan.origin==RecoveryCopyOrigin.COMMITTED_PRIMARY && primaryPlan.seed==-19L)
        check(copy()==RecoveredSlotCopy.COPIED)
        check(Files.readAllBytes(destination).contentEquals(original) && slots.open(target).mayAutosave)
        check(Files.readAllBytes(a).contentEquals(original) && Files.readAllBytes(pending).contentEquals(divergent))
        Files.delete(destination)

        Files.write(a,damage)
        Files.write(bak,oldest)
        val backupPlan=checkNotNull(slots.previewRecoveryCopy(source))
        check(backupPlan.origin==RecoveryCopyOrigin.COMMITTED_BACKUP && backupPlan.seed==-19L)
        check(copy(preview=primaryPlan)==RecoveredSlotCopy.STALE_SOURCE && Files.notExists(destination))
        val laterSameSeed=Sandbox.begin(-19).also { repeat(190){_->it.tick()} }.encode()
        Files.write(bak,laterSameSeed)
        check(copy(preview=backupPlan)==RecoveredSlotCopy.STALE_SOURCE && Files.notExists(destination))
        check(Files.readAllBytes(bak).contentEquals(laterSameSeed))
        Files.write(bak,oldest)
        Files.write(otherPrimary,damage)
        Files.write(otherBackup,oldest)
        check(slots.copyRecovered(other,target,backupPlan)==RecoveredSlotCopy.STALE_SOURCE)
        check(Files.notExists(destination) && Files.notExists(uncommittedTarget))
        check(Files.readAllBytes(otherPrimary).contentEquals(damage) && Files.readAllBytes(otherBackup).contentEquals(oldest))
        Files.write(targetBackup,divergent)
        check(copy()==RecoveredSlotCopy.REFUSED_DESTINATION)
        check(Files.notExists(destination) && Files.notExists(uncommittedTarget) &&
            Files.readAllBytes(targetBackup).contentEquals(divergent))
        Files.delete(targetBackup)
        Files.write(uncommittedTarget,divergent)
        check(copy()==RecoveredSlotCopy.REFUSED_DESTINATION)
        check(Files.notExists(destination) && Files.readAllBytes(uncommittedTarget).contentEquals(divergent))
        Files.delete(uncommittedTarget)
        check(copy()==RecoveredSlotCopy.COPIED)
        check(Files.readAllBytes(destination).contentEquals(oldest))
        check(slots.open(target).mayAutosave && slots.open(target).seed==-19L)
        check(!slots.open(source).mayAutosave && Files.readAllBytes(a).contentEquals(damage) &&
            Files.readAllBytes(bak).contentEquals(oldest) && Files.readAllBytes(pending).contentEquals(divergent))
        check(copy()==RecoveredSlotCopy.REFUSED_DESTINATION)
        check(Files.readAllBytes(destination).contentEquals(oldest))
        Files.delete(destination)

        Files.write(a,divergent)
        check(slots.previewRecoveryCopy(source)?.origin==RecoveryCopyOrigin.COMMITTED_PRIMARY)
        check(copy()==RecoveredSlotCopy.COPIED)
        check(Files.readAllBytes(destination).contentEquals(divergent))
        check(Files.readAllBytes(bak).contentEquals(oldest) && Files.notExists(uncommittedTarget))
    } finally {
        for(f in listOf(a,bak,pending,destination,uncommittedTarget,targetBackup,otherPrimary,otherBackup)) Files.deleteIfExists(f)
        Files.delete(dir)
    }
    println("Recovery fork: exact legacy backup/committed primary, originals unchanged, no overwrite, stale confirmation or pending-only promotion")
}
