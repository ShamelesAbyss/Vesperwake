package com.shamelessabyss.vesperwake.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32
import kotlin.math.floor

fun checkPortableDonorRecipientRoundTrip() {
    val donorRoot=Files.createTempDirectory("vw-portable-donor")
    val recipientRoot=Files.createTempDirectory("vw-portable-recipient")
    val donor=SlotDirectory(donorRoot); val recipient=SlotDirectory(recipientRoot)
    val from=WorldSlot.LEGACY; val to=WorldSlot.TWO
    val original=Sandbox.begin(-19)
    val x=floor(original.x).toInt()
    check(original.workMine(x,original.groundDatum(x))==MineResult.MINED)
    repeat(137){original.tick()}
    val versionTwo=original.encode().let{it.copyOf(it.size-1)}
    ByteBuffer.wrap(versionTwo).putInt(4,2).putInt(versionTwo.size-4,
        CRC32().apply{update(versionTwo,0,versionTwo.size-4)}.value.toInt())
    val donorSave=donorRoot.resolve(from.basename)
    val residentSave=recipientRoot.resolve(WorldSlot.ONE.basename)
    val targetSave=recipientRoot.resolve(to.basename)
    val resident=Sandbox.begin(6).encode()
    val pending=recipientRoot.resolve(to.basename+".new")
    val backup=recipientRoot.resolve(to.basename+".bak")
    var offset=0; var mixedCalls=0; var fallbackCalls=0
    try {
        Files.write(donorSave,versionTwo)
        Files.write(residentSave,resident)
        check(recipient.open(to).state==SlotState.VACANT)
        val approved=checkNotNull(donor.previewPortableExport(from))
        check(approved.source==from && approved.seed==-19L && approved.origin==RecoveryCopyOrigin.COMMITTED_PRIMARY)
        val bytes=(donor.exportPortable(from,approved) as PortableExportResult.Exported).envelopeBytes()
        var oversizedReads=0
        val tooLong=object:InputStream() {
            override fun read():Int { oversizedReads++; return 0 }
            override fun read(b:ByteArray,off:Int,len:Int):Int {
                b.fill(0,off,off+len); oversizedReads+=len; return len
            }
        }
        check(runCatching{PortableWorldSaveInput.read(tooLong)}.exceptionOrNull() is IllegalArgumentException)
        check(oversizedReads==PortableWorldSave.MAX_ENVELOPE_BYTES+1 && recipient.open(to).state==SlotState.VACANT)
        val fragments=object:InputStream() {
            override fun read():Int {
                fallbackCalls++
                return if(offset==bytes.size) -1 else bytes[offset++].toInt() and 0xff
            }
            override fun read(b:ByteArray,off:Int,len:Int):Int {
                mixedCalls++
                if(offset==bytes.size) return -1
                if(mixedCalls%5==0) return 0
                val n=minOf(3,len,bytes.size-offset)
                bytes.copyInto(b,off,offset,offset+n); offset+=n
                return n
            }
        }
        val verified=fragments.use{PortableWorldSaveInput.read(it)}
        check(offset==bytes.size && fallbackCalls>0 && mixedCalls>1)
        check(verified.seed==-19L && verified.saveVersion==2 && verified.originalBytes().contentEquals(versionTwo))
        val imported=recipient.importPortable(to,verified)
        check(imported.status==PortableImportStatus.IMPORTED && imported.slotState==SlotState.READY && imported.seed==-19L)
        check(Files.readAllBytes(targetSave).contentEquals(versionTwo) && Files.notExists(pending) && Files.notExists(backup))
        val playable=checkNotNull(recipient.open(to).world)
        val control=checkNotNull(donor.open(from).world)
        check(playable.clockTicks==137L && playable.count(Tile.MOSS)==1)
        check(playable.encode().contentEquals(control.encode()))
        repeat(720){i ->
            val step=Input(jump=i%31==0,move=i/30%3-1)
            playable.tick(step); control.tick(step)
            check(playable.encode().contentEquals(control.encode()))
        }
        check(Files.readAllBytes(targetSave).contentEquals(versionTwo))
        check(Files.readAllBytes(donorSave).contentEquals(versionTwo) && Files.readAllBytes(residentSave).contentEquals(resident))
        check(Files.list(donorRoot).use{it.count()}==1L && Files.list(recipientRoot).use{it.count()}==2L)
    } finally {
        for(dir in listOf(donorRoot,recipientRoot)) {
            Files.newDirectoryStream(dir).use{it.forEach{child->Files.deleteIfExists(child)}}
            Files.deleteIfExists(dir)
        }
    }
    println("Portable donor-to-recipient host round trip: exact earned v2 bytes, fragmented and capped reads, 720 next ticks, original and sibling untouched")
}
