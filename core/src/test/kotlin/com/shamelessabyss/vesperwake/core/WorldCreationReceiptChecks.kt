package com.shamelessabyss.vesperwake.core

import java.nio.file.Files

fun checkWorldCreationReceipts() {
    val dir=Files.createTempDirectory("vesper-create-receipt")
    val slots=SlotDirectory(dir)
    val slot=WorldSlot.ONE
    val primary=dir.resolve(slot.basename)
    val pending=dir.resolve(slot.basename+".new")
    val backup=dir.resolve(slot.basename+".bak")
    val legacy=dir.resolve(WorldSlot.LEGACY.basename)
    val before=Sandbox.begin(6L).encode()
    fun names()=Files.list(dir).use{it.map{p->p.fileName.toString()}.sorted().toList()}
    fun remains(bytes:ByteArray) {
        check(names()==listOf(slot.basename) && Files.readAllBytes(primary).contentEquals(bytes))
    }
    fun refused(bytes:ByteArray,request:String,observedSeed:Long) {
        val receipt=slots.createWithReceipt(slot,request)
        check(receipt.status==WorldCreationStatus.NOT_CREATED)
        check(receipt.opening.state==SlotState.READY && receipt.opening.seed==observedSeed)
        check(checkNotNull(receipt.opening.world).encode().contentEquals(bytes))
        remains(bytes)
    }
    try {
        for(bad in listOf("","6 ","9223372036854775808")) {
            val receipt=slots.createWithReceipt(slot,bad)
            check(receipt.status==WorldCreationStatus.NOT_CREATED && receipt.opening.state==SlotState.VACANT)
            check(names().isEmpty())
        }
        val original=slots.createWithReceipt(WorldSlot.LEGACY,"6")
        check(original.status==WorldCreationStatus.NOT_CREATED && original.opening.state==SlotState.VACANT)
        check(Files.notExists(legacy) && names().isEmpty())
        Files.write(pending,before)
        val interrupted=slots.createWithReceipt(slot,"6")
        check(interrupted.status==WorldCreationStatus.NOT_CREATED && interrupted.opening.state==SlotState.INTERRUPTED)
        check(names()==listOf(slot.basename+".new") && Files.readAllBytes(pending).contentEquals(before))
        Files.delete(pending)
        Files.write(backup,before)
        val readOnly=slots.createWithReceipt(slot,"6")
        check(readOnly.status==WorldCreationStatus.NOT_CREATED && readOnly.opening.state==SlotState.READ_ONLY)
        check(names()==listOf(slot.basename+".bak") && Files.readAllBytes(backup).contentEquals(before))
        Files.delete(backup)
        val created=slots.createWithReceipt(slot,"6")
        check(created.status==WorldCreationStatus.CREATED && created.opening.mayAutosave &&
            checkNotNull(created.opening.world).encode().contentEquals(before))
        remains(before)
        refused(before,"6",6L)
        check(slots.create(slot,"6").seed==6L); remains(before)
        refused(before,"7",6L)
        val progressed=Sandbox.begin(6L).also{s->repeat(150){s.tick()}}.encode()
        check(!progressed.contentEquals(before))
        Files.write(primary,progressed)
        refused(progressed,"6",6L)
        val foreign=Sandbox.begin(-19L).encode()
        Files.write(primary,foreign)
        refused(foreign,"6",-19L)
    } finally {
        listOf(primary,pending,backup,legacy).forEach{Files.deleteIfExists(it)}
        Files.delete(dir)
    }
    println("World creation receipt: pristine publication, unchanged existing READY, pending, backup-only, invalid and legacy passed")
}
