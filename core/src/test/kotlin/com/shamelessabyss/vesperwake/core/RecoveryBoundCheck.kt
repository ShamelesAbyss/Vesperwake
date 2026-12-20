package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32

fun checkBoundedRecoveryCopy() {
    fun stamp(bytes:ByteArray)=ByteBuffer.wrap(bytes).putInt(bytes.size-4,
        CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    val source=Sandbox.begin(8).encode()
    val cap=ByteArray(Sandbox.MAX_SAVE_LENGTH)
    check(cap.size==source.size+30+9*Sandbox.MAX_EDITS)
    val write=ByteBuffer.wrap(cap).put(source,0,57).putInt(Sandbox.MAX_EDITS)
    repeat(Sandbox.MAX_EDITS){i->write.putInt(1000+i).putInt(-80).put(Tile.STONE.ordinal.toByte())}
    write.put(source,61,9)
    val maxLegacy=cap.copyOf(cap.size-30)
    stamp(maxLegacy)
    check(Sandbox.decode(maxLegacy).encode().contentEquals(maxLegacy))
    write.putInt(4,5).putInt(0).putInt(6).putLong(0L)
        .put(2.toByte()).put(1.toByte()).putInt(2).putInt(1).putInt(0)
    stamp(cap)
    check(Sandbox.decode(cap).encode().contentEquals(cap))
    val legacy=Sandbox.begin(-19).also{g->repeat(97){g.tick()}}.encode().let{it.copyOf(it.size-1)}
    ByteBuffer.wrap(legacy).putInt(4,2)
    stamp(legacy)
    check(Sandbox.decode(legacy).clockTicks==97L)
    val excess=cap.copyOf(cap.size+1)
    val root=Files.createTempDirectory("vw-bound-copy")
    val src=WorldSlot.ONE
    val dst=WorldSlot.TWO
    val p=root.resolve(src.basename)
    val backup=root.resolve(src.basename+".bak")
    val copied=root.resolve(dst.basename)
    val short=byteArrayOf(1,2,3)
    val slots=SlotDirectory(root)
    try {
        Files.write(p,cap); Files.write(backup,legacy)
        val largest=checkNotNull(slots.previewRecoveryCopy(src))
        check(largest.origin==RecoveryCopyOrigin.COMMITTED_PRIMARY && largest.seed==8L)
        check(slots.copyRecovered(src,dst,largest)==RecoveredSlotCopy.COPIED)
        check(Files.readAllBytes(copied).contentEquals(cap) && slots.open(dst).mayAutosave)
        Files.delete(copied)
        Files.write(p,excess)
        val fallback=checkNotNull(slots.previewRecoveryCopy(src))
        check(fallback.origin==RecoveryCopyOrigin.COMMITTED_BACKUP && fallback.seed==-19L)
        check(slots.copyRecovered(src,dst,largest)==RecoveredSlotCopy.STALE_SOURCE && Files.notExists(copied))
        Files.write(copied,short)
        check(slots.copyRecovered(src,dst,fallback)==RecoveredSlotCopy.REFUSED_DESTINATION)
        check(Files.readAllBytes(copied).contentEquals(short))
        Files.delete(copied)
        check(slots.copyRecovered(src,dst,fallback)==RecoveredSlotCopy.COPIED)
        check(Files.readAllBytes(copied).contentEquals(legacy) && slots.open(dst).world?.clockTicks==97L)
        check(Files.readAllBytes(p).contentEquals(excess) && Files.readAllBytes(backup).contentEquals(legacy))
    } finally {
        Files.newDirectoryStream(root).use { paths -> paths.forEach{Files.deleteIfExists(it)} }
        Files.deleteIfExists(root)
    }
    println("Recovery copy byte bound: maximum ${cap.size} accepted, ${excess.size} falls back, short destination preserved, v2 exact")
}
