package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32

fun checkPortableSlotImport() {
    val root=Files.createTempDirectory("vw-portable-slot-import")
    val slots=SlotDirectory(root)
    val target=WorldSlot.TWO
    val other=WorldSlot.ONE
    val selected=root.resolve(other.basename)
    val legacyPath=root.resolve(WorldSlot.LEGACY.basename)
    val primary=root.resolve(target.basename)
    val pending=root.resolve(target.basename+".new")
    val backup=root.resolve(target.basename+".bak")
    val active=Sandbox.begin(6).encode()
    val exact=Sandbox.begin(-19).also{s->repeat(97){s.tick()}}.encode().let{it.copyOf(it.size-1)}
    ByteBuffer.wrap(exact).putInt(4,2).putInt(exact.size-4,
        CRC32().apply{update(exact,0,exact.size-4)}.value.toInt())
    val original=PortableWorldSave.encode(exact)
    val verified=PortableWorldSave.decode(original)
    fun noTarget()=check(Files.notExists(primary) && Files.notExists(pending) && Files.notExists(backup))
    try {
        Files.write(selected,active)
        Files.write(legacyPath,active)
        check(slots.importPortable(WorldSlot.LEGACY,verified).status==PortableImportStatus.REFUSED_DESTINATION)
        for(each in listOf(primary,backup,pending)) {
            Files.write(each,exact)
            check(slots.importPortable(target,verified).status==PortableImportStatus.REFUSED_DESTINATION)
            check(Files.readAllBytes(each).contentEquals(exact))
            Files.delete(each); noTarget()
        }
        val immediate=slots.importPortable(target,verified){true}
        check(immediate.status==PortableImportStatus.CANCELED && immediate.slotState==SlotState.VACANT)
        noTarget()
        var checkpoints=0
        val stopAtStage=slots.importPortable(target,verified) {
            when(++checkpoints) {
                1 -> { noTarget(); false }
                2 -> {
                    check(Files.notExists(primary) && Files.notExists(backup))
                    check(Files.readAllBytes(pending).contentEquals(exact))
                    true
                }
                else -> error("Unexpected write after staged cancellation")
            }
        }
        check(checkpoints==2 && stopAtStage.status==PortableImportStatus.INTERRUPTED)
        check(stopAtStage.slotState==SlotState.INTERRUPTED && stopAtStage.seed==null)
        check(Files.notExists(primary) && Files.notExists(backup) && Files.readAllBytes(pending).contentEquals(exact))
        check(slots.importPortable(target,verified).status==PortableImportStatus.REFUSED_DESTINATION)
        Files.delete(pending) // Test reset only.
        noTarget()

        checkpoints=0
        val stopped=slots.importPortable(target,verified) {
            when(++checkpoints) {
                1 -> { noTarget(); false }
                2 -> {
                    check(Files.notExists(primary) && Files.readAllBytes(pending).contentEquals(exact))
                    false
                }
                3 -> {
                    check(Files.readAllBytes(primary).contentEquals(exact) && Files.readAllBytes(pending).contentEquals(exact))
                    true
                }
                else -> error("Unexpected publication checkpoint")
            }
        }
        check(checkpoints==3 && stopped.status==PortableImportStatus.INTERRUPTED)
        check(stopped.slotState==SlotState.READ_ONLY && stopped.seed==-19L)
        check(slots.open(target).state==SlotState.READ_ONLY && slots.open(target).world?.clockTicks==97L)
        check(Files.readAllBytes(primary).contentEquals(exact) && Files.readAllBytes(pending).contentEquals(exact))
        check(slots.importPortable(target,verified).status==PortableImportStatus.REFUSED_DESTINATION)
        check(Files.readAllBytes(primary).contentEquals(exact) && Files.readAllBytes(pending).contentEquals(exact))
        Files.delete(primary); Files.delete(pending) // Test reset only.
        val committed=slots.importPortable(target,verified)
        check(committed.status==PortableImportStatus.IMPORTED && committed.slotState==SlotState.READY && committed.seed==-19L)
        check(Files.readAllBytes(primary).contentEquals(exact) && Files.notExists(pending) && Files.notExists(backup))
        check(slots.open(target).world?.clockTicks==97L)
        check(Files.readAllBytes(selected).contentEquals(active) && Files.readAllBytes(legacyPath).contentEquals(active))
        check(verified.originalBytes().contentEquals(exact) && original.contentEquals(PortableWorldSave.encode(exact)))
    } finally {
        Files.newDirectoryStream(root).use { files -> files.forEach{Files.deleteIfExists(it)} }
        Files.deleteIfExists(root)
    }
    println("Portable slot import: exact v2, same-byte refusal, pre-write and post-stage cancellation, interrupted valid-primary preservation, sibling unchanged")
}
