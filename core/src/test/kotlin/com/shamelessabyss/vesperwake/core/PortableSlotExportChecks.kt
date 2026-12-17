package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32

fun checkPortableSlotExport() {
    val root=Files.createTempDirectory("vw-portable-slot-export")
    val slots=SlotDirectory(root)
    val source=WorldSlot.LEGACY
    val other=WorldSlot.ONE
    val p=root.resolve(source.basename)
    val backup=root.resolve(source.basename+".bak")
    val pending=root.resolve(source.basename+".new")
    val cousin=root.resolve(other.basename)
    fun v2(ticks:Int):ByteArray {
        val raw=Sandbox.begin(-19).also{s->repeat(ticks){s.tick()}}.encode().let{it.copyOf(it.size-1)}
        ByteBuffer.wrap(raw).putInt(4,2).putInt(raw.size-4,
            CRC32().apply{update(raw,0,raw.size-4)}.value.toInt())
        return raw
    }
    val first=v2(97); val later=v2(147)
    val different=Sandbox.begin(6).encode()
    fun checked(preview:PortableExportPreview,bytes:ByteArray) {
        val out=slots.exportPortable(source,preview) as PortableExportResult.Exported
        val exposed=out.envelopeBytes()
        val verified=PortableWorldSave.decode(exposed)
        check(verified.seed==-19L && verified.saveVersion==2 && verified.originalBytes().contentEquals(bytes))
        exposed.fill(0)
        check(PortableWorldSave.decode(out.envelopeBytes()).originalBytes().contentEquals(bytes))
    }
    try {
        check(slots.previewPortableExport(source)==null)
        Files.write(pending,different)
        check(slots.previewPortableExport(source)==null && Files.readAllBytes(pending).contentEquals(different))
        Files.delete(pending)
        Files.write(p,first)
        val healthy=checkNotNull(slots.previewPortableExport(source))
        check(healthy.source==source && healthy.origin==RecoveryCopyOrigin.COMMITTED_PRIMARY && healthy.seed==-19L)
        checked(healthy,first)
        Files.write(cousin,first)
        check(slots.exportPortable(other,healthy)==PortableExportResult.StaleSource)
        Files.write(p,later)
        check(slots.exportPortable(source,healthy)==PortableExportResult.StaleSource)
        checked(checkNotNull(slots.previewPortableExport(source)),later)
        Files.write(p,first)
        Files.write(backup,first)
        check(slots.previewPortableExport(source)?.origin==RecoveryCopyOrigin.COMMITTED_PRIMARY)
        checked(healthy,first)
        Files.delete(p)
        Files.write(pending,different)
        val previous=checkNotNull(slots.previewPortableExport(source))
        check(previous.origin==RecoveryCopyOrigin.COMMITTED_BACKUP)
        check(slots.exportPortable(source,healthy)==PortableExportResult.StaleSource)
        checked(previous,first)
        Files.createDirectory(p)
        checked(previous,first)
        Files.delete(backup)
        check(slots.previewPortableExport(source)==null)
        check(slots.exportPortable(source,previous)==PortableExportResult.NoCommittedSource)
        check(Files.isDirectory(p) && Files.readAllBytes(pending).contentEquals(different) &&
            Files.readAllBytes(cousin).contentEquals(first))
    } finally {
        Files.newDirectoryStream(root).use { list -> list.forEach{Files.deleteIfExists(it)} }
        Files.deleteIfExists(root)
    }
    println("Portable export: healthy exact v2, stale bytes/origin/slot, backup with missing/unreadable primary, pending never exported")
}
