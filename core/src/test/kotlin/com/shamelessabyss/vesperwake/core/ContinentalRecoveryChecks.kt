package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

private fun crc(bytes: ByteArray): Int =
    CRC32().apply { update(bytes, 0, bytes.size - 4) }.value.toInt()

private fun slot(seed: Long, id: Byte, poseX: Double): ByteArray {
    val inner=Sandbox.begin(seed).encode()
    ByteBuffer.wrap(inner).putDouble(16, poseX).putInt(inner.size-4, crc(inner))
    val bytes=ByteArray(inner.size+42)
    val out=ByteBuffer.wrap(bytes)
    out.putInt(0x56504331).putShort(1).putShort(1)
    repeat(16) { out.put(id) }
    out.putLong(seed).put(0).put(0).putInt(inner.size).put(inner).putInt(crc(bytes))
    return bytes
}

fun main() {
    val primary=slot(-7, 1, 3.5)
    val previous=slot(-7, 1, 1.5)
    fun files(current: ByteArray, backup: ByteArray) =
        SlotFiles(SaveCandidate(true,current), SaveCandidate(true,backup), false)
    val oldBytes=previous.copyOf()
    val oldPrimary=primary.copyOf()
    var seen: ByteArray?=null
    val backend=object:NativeSessionBackend {
        override val isActive = true
        override fun worldBegin(seed:Long):Long = error("recovery created a new world")
        override fun worldDecode(bytes:ByteArray):Long {
            seen=bytes.copyOf()
            return 7
        }
        override fun worldEncode():ByteArray = error("read-only recovery must not encode")
        override fun readSnapshot(outPose3:DoubleArray,outInv6:IntArray,outMeta4:LongArray):Int {
            val mirror=Sandbox.decodeNativeSlotMirror(checkNotNull(seen))
            outPose3[0]=mirror.x
            outPose3[1]=mirror.y
            outMeta4[0]=mirror.clockTicks
            for (tile in Tile.entries) outInv6[tile.ordinal]=mirror.count(tile)
            return 0
        }
    }
    val loader=WorldSessionLoader()
    check(WorldSlots.planRecoveryCopy(WorldSlot.ONE, files(primary,previous))==null)
    val ready=loader.loadSlot(WorldSlot.ONE,files(primary,previous),WorldLoadProvenance.RESTORE,backend=backend)
    check(ready is SessionLoadOutcome.Ready && ready.world.x==1.5 && !ready.mayAutosave)
    check(seen!!.contentEquals(previous))
    check(previous.contentEquals(oldBytes) && primary.contentEquals(oldPrimary))
    seen=null
    val foreign=loader.loadSlot(WorldSlot.ONE,files(primary,slot(-7,2,1.5)),WorldLoadProvenance.RESTORE,backend=backend)
    check(foreign is SessionLoadOutcome.Failed && !foreign.recoverableBackup && seen==null)
    val course=primary.copyOf().also { it[it.lastIndex]=(it.last().toInt() xor 1).toByte() }
    val blocked=loader.loadSlot(WorldSlot.ONE,files(course,previous),WorldLoadProvenance.OPEN,backend=backend)
    check(blocked is SessionLoadOutcome.Failed && blocked.recoverableBackup && blocked.originalPreserved)
    check(seen==null)
    val rescue=loader.loadSlot(WorldSlot.ONE,files(course,previous),WorldLoadProvenance.RESTORE,backend=backend)
    check(rescue is SessionLoadOutcome.Ready && !rescue.mayAutosave && seen!!.contentEquals(previous))
    println("CONTINENTAL_BACKUP_RECOVERY_PASS")
}
