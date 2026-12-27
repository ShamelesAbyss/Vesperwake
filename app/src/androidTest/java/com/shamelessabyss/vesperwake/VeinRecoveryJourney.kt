// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.*
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32

/** Use the paid pit journey's own generations, never a real slot. A plausible
 * coordinate with valid checksums still has to be an actual ore deposit. */
internal object VeinRecoveryJourney {
    fun verify(runner:Instrumentation, rt:EidolithNativeRuntime, prior:ByteArray, filled:ByteArray) {
        val file=filled.copyOf()
        val view=ByteBuffer.wrap(file)
        val start=38
        val end=start+view.getInt(34)
        check(view.getInt(start+4)==6)
        val veins=view.getShort(start+57).toInt()
        val edits=view.getShort(start+59).toInt()
        check(veins in 1..2048 && edits in 0..2048)
        // The first small, unpacked journal entry becomes (0, 0), open
        // sky on this seed. The same negative case is in vein_save.rs.
        view.putInt(start+85+edits*5,0x20001000)
        fun seal(from:Int,until:Int) {
            val crc=CRC32().apply { update(file,from,until-from-4) }
            view.putInt(until-4,crc.value.toInt())
        }
        seal(start,end)
        seal(0,file.size)
        val root=Files.createTempDirectory(runner.targetContext.cacheDir.toPath(),"pit-recovery-")
        val slot=WorldSlot.ONE
        val primary=root.resolve(slot.basename)
        val backup=root.resolve(slot.basename+".verified")
        val directory=SlotDirectory(root)
        try {
            check(directory.createContinentalWithReceipt(slot,prior).status==WorldCreationStatus.CREATED)
            check(directory.commitCurrent(slot,prior,filled))
            Files.write(primary,file)
            check(directory.open(slot).state==SlotState.READY && !directory.files(slot).backup.exists)
            val session=WorldSessionLoader()
            var calls=0
            val native=object:NativeSessionBackend {
                override val isActive get()=rt.isActive
                override fun worldBegin(seed:Long):Long=error("No new world during recovery")
                override fun worldDecode(bytes:ByteArray):Long {
                    calls++
                    check(bytes.contentEquals(if(calls==1)file else prior))
                    return rt.worldDecode(bytes)
                }
                override fun worldEncode()=rt.worldEncode()
                override fun readSnapshot(outPose3:DoubleArray,outInv6:IntArray,outMeta4:LongArray)=
                    rt.worldReadSnapshot(outPose3,outInv6,outMeta4)
            }
            fun load(mode:WorldLoadProvenance)=session.loadStoredSlot(
                directory,slot,directory.files(slot),mode,backend=native)
            val offer=load(WorldLoadProvenance.OPEN)
            check(offer is SessionLoadOutcome.Failed && offer.reason=="native_world_decode_failed" &&
                offer.recoverableBackup && offer.originalPreserved && calls==1)
            val opened=load(WorldLoadProvenance.RESTORE)
            check(opened is SessionLoadOutcome.Ready && !opened.mayAutosave && calls==2)
            check(prior.contentEquals(rt.worldEncode()))
            check(file.contentEquals(Files.readAllBytes(primary)) && prior.contentEquals(Files.readAllBytes(backup)))
        } finally {
            Files.deleteIfExists(primary)
            Files.deleteIfExists(backup)
            Files.deleteIfExists(root)
        }
    }
}
