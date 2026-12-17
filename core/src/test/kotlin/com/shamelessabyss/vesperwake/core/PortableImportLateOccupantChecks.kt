package com.shamelessabyss.vesperwake.core

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.CRC32
import kotlin.math.floor

/** Verified bytes do not grant permission to overwrite a newly occupied slot. */
fun checkPortableImportPreservesLateOccupant() {
    val dir=Files.createTempDirectory("vw-import-vacancy-race")
    val target=WorldSlot.TWO
    val primary=dir.resolve(target.basename)
    val pending=dir.resolve(target.basename+".new")
    val resident=dir.resolve(WorldSlot.LEGACY.basename)
    val original=Sandbox.begin(6).encode()
    val competing=Sandbox.begin(23).also { run->repeat(17) { run.tick() } }.encode()
    val source=Sandbox.begin(-19)
    val x=floor(source.x).toInt()
    check(source.workMine(x,source.groundDatum(x))==MineResult.MINED)
    val v1=source.encode().let { it.copyOf(it.size-9) }
    ByteBuffer.wrap(v1).putInt(4,1).putInt(v1.size-4,CRC32().apply { update(v1,0,v1.size-4) }.value.toInt())
    val envelope=PortableWorldSave.encode(v1)
    val slots=SlotDirectory(dir)
    val vacancyRead=CountDownLatch(1)
    val occupantReady=CountDownLatch(1)
    val failure=AtomicReference<Throwable?>(null)
    val actor=Thread {
        try {
            check(vacancyRead.await(5,TimeUnit.SECONDS))
            Files.write(primary,competing,StandardOpenOption.CREATE_NEW)
        } catch(t:Throwable) {
            failure.set(t)
        } finally {
            occupantReady.countDown()
        }
    }
    try {
        Files.write(resident,original,StandardOpenOption.CREATE_NEW)
        val corrupt=envelope.copyOf().apply { this[lastIndex]=(last().toInt() xor 1).toByte() }
        for(input in listOf(envelope.copyOf(envelope.size-1),corrupt)) {
            check(runCatching { ByteArrayInputStream(input).use { PortableWorldSaveInput.read(it) } }.isFailure)
            check(slots.open(target).state==SlotState.VACANT)
        }
        val verified=ByteArrayInputStream(envelope).use { PortableWorldSaveInput.read(it) }
        check(verified.saveVersion==1 && verified.originalBytes().contentEquals(v1))
        actor.start()
        val receipt=slots.importPortable(target,verified) {
            vacancyRead.countDown()
            check(occupantReady.await(5,TimeUnit.SECONDS))
            check(failure.get()==null)
            false
        }
        check(receipt.status==PortableImportStatus.INTERRUPTED && receipt.slotState==SlotState.READ_ONLY && receipt.seed==23L)
        check(Files.readAllBytes(primary).contentEquals(competing) && Files.readAllBytes(pending).contentEquals(v1))
        val observed=slots.open(target)
        check(!observed.mayAutosave && observed.world?.clockTicks==17L && observed.world?.seed==23L)
        check(slots.importPortable(target,verified).status==PortableImportStatus.REFUSED_DESTINATION)
        check(Files.readAllBytes(primary).contentEquals(competing) && Files.readAllBytes(pending).contentEquals(v1))
        check(slots.importPortable(WorldSlot.THREE,verified).status==PortableImportStatus.IMPORTED)
        val copy=slots.open(WorldSlot.THREE)
        check(copy.mayAutosave && copy.world?.seed==-19L && copy.world?.count(Tile.MOSS)==1 && copy.world?.clockTicks==0L)
        check(Files.readAllBytes(dir.resolve(WorldSlot.THREE.basename)).contentEquals(v1))
        check(Files.readAllBytes(resident).contentEquals(original))
    } finally {
        vacancyRead.countDown()
        actor.join(6000)
        check(!actor.isAlive)
        Files.newDirectoryStream(dir).use { children->children.forEach { Files.deleteIfExists(it) } }
        Files.deleteIfExists(dir)
    }
    println("PORTABLE_LATE_OCCUPANT_PASS: exact v1, corrupt/truncated rejection, resident unchanged, interrupted incoming bytes preserved")
}
