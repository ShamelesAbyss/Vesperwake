// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import java.util.zip.ZipInputStream

internal fun checkContinentalArchive() {
    val root=Files.createTempDirectory("vesper-archive")
    val dir=SlotDirectory(root)
    val slot=WorldSlot.numbered(15)
    val primary=root.resolve(slot.basename)
    val destination=root.resolve("example.zip")
    val fixture=checkNotNull(ContinentalArchive::class.java.getResourceAsStream("/nightfall_hard.hex"))
        .bufferedReader().use { it.readText().trim() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    val id=UUID.fromString("81020304-0506-0708-090a-0b0c0d0e0f10")
    val seed=-716092311L
    // Admission itself is exercised in the Rust FFI tests. Check both outcomes here.
    var calls=0
    val allow:(ByteArray,UUID)->Boolean={ _,owner -> calls++;owner==id }
    fun matches(data:ByteArray,expected:ByteArray)=ContinentalArchive.matches(ByteArrayInputStream(data),expected)
    try {
        check(dir.createContinentalWithReceipt(slot,fixture).status==WorldCreationStatus.CREATED)
        check(ContinentalArchive.review(dir,slot,id,0,allow)==null)
        check(ContinentalArchive.review(dir,slot,UUID(1,2),seed,allow)==null && calls==0)
        check(ContinentalArchive.review(dir,slot,id,seed){ _,_->false }==null)
        val preview=checkNotNull(ContinentalArchive.review(dir,slot,id,seed,allow))
        check(preview.seed==seed && preview.id==id && preview.profile==5 && preview.size==1)
        check(preview.document(dir){ _,_->false }==null)
        val bytes=checkNotNull(preview.document(dir,allow))
        check(calls==2 && preview.saveBytes==fixture.size)
        val digest=MessageDigest.getInstance("SHA-256").digest(fixture).joinToString(""){"%02x".format(it)}
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            check(zip.nextEntry.name=="expedition.vpc1" && zip.readBytes().contentEquals(fixture))
            check(zip.nextEntry.name=="SHA256SUMS" && zip.readBytes().decodeToString()=="$digest  expedition.vpc1\n")
            check(zip.nextEntry.name=="Expedition.txt")
            val text=zip.readBytes().decodeToString()
            check(id.toString() in text && seed.toString() in text && "cannot be imported" in text)
            check(zip.nextEntry==null)
        }
        check(dir.previewPortableExport(slot)==null && dir.files(WorldSlot.ONE).vacant)
        for(input in listOf(bytes,fixture)) {
            check(runCatching { PortableWorldSaveInput.read(ByteArrayInputStream(input)) }.isFailure)
            check(runCatching { PortableWorldSave.encode(input) }.isFailure)
        }
        Files.write(destination,byteArrayOf(17))
        FileChannel.open(destination,WRITE).use {
            check(PortableWorldSaveOutput.writeArchive(it,0,bytes)==PortableWorldSaveOutput.Result.NONEMPTY)
        }
        check(Files.readAllBytes(destination).contentEquals(byteArrayOf(17)))
        Files.write(destination,ByteArray(0))
        FileChannel.open(destination,WRITE).use {
            check(PortableWorldSaveOutput.writeArchive(it,-1,bytes)==PortableWorldSaveOutput.Result.UNKNOWN_LENGTH)
            check(runCatching { PortableWorldSaveOutput.writeArchive(it,0,bytes){true} }.exceptionOrNull() is CancellationException)
            check(it.size()==0L)
            check(PortableWorldSaveOutput.writeArchive(it,0,bytes)==PortableWorldSaveOutput.Result.WRITTEN)
        }
        val saved=Files.readAllBytes(destination)
        check(matches(saved,bytes) && !matches(saved+0.toByte(),bytes) && !matches(saved.copyOf(saved.size-1),bytes))
        check(!matches(saved.also { it[22]=(it[22].toInt() xor 1).toByte() },bytes))
        check(runCatching { ContinentalArchive.matches(ByteArrayInputStream(bytes),bytes){true} }
            .exceptionOrNull() is CancellationException)
        for(ext in listOf(".new",".bak")) {
            val other=root.resolve(slot.basename+ext)
            Files.write(other,fixture)
            check(preview.document(dir,allow)==null)
            check(Files.readAllBytes(other).contentEquals(fixture))
            Files.delete(other)
        }
        check(Files.readAllBytes(primary).contentEquals(fixture))
        // A different valid WAY1 mask under the very same ID still invalidates approval.
        val changed=fixture.copyOf()
        val end=changed.size-4
        changed[end-1]=(changed[end-1].toInt() xor 1).toByte()
        ByteBuffer.wrap(changed).putInt(end,CRC32().apply { update(changed,0,end) }.value.toInt())
        Files.write(primary,changed)
        check(ContinentalArchive.review(dir,slot,id,seed,allow)!=null && preview.document(dir,allow)==null)
        Files.write(primary,fixture.copyOf(10))
        check(preview.document(dir,allow)==null && Files.size(primary)==10L)
        println("CONTINENTAL_ARCHIVE_PASS exact ZIP, stale approval, existing destination, cancellation, no import")
    } finally {
        Files.newDirectoryStream(root).use { paths -> paths.forEach { Files.delete(it) } }
        Files.delete(root)
    }
}
