package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** All callers use the one simulation/storage lane and app-private directory. */
class SlotDirectory(private val root:Path) {
    private fun base(slot:WorldSlot)=root.resolve(slot.basename)
    private fun staged(slot:WorldSlot)=root.resolve(slot.basename+".new")
    private fun previous(slot:WorldSlot)=root.resolve(slot.basename+".bak")
    private fun exists(path:Path)=!Files.notExists(path,LinkOption.NOFOLLOW_LINKS)
    private fun candidate(path:Path):SaveCandidate {
        if(!exists(path)) return SaveCandidate(false,null)
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) return SaveCandidate(true,null)
        val bytes=try {
            Files.newInputStream(path).use { source ->
                val bound=ByteArray(Sandbox.MAX_SAVE_LENGTH+1)
                var used=0
                while(used<bound.size) {
                    val n=source.read(bound,used,bound.size-used)
                    if(n<=0) break
                    used+=n
                }
                if(used>Sandbox.MAX_SAVE_LENGTH) null else bound.copyOf(used)
            }
        } catch(_:Exception) { null }
        return SaveCandidate(true,bytes)
    }
    fun files(slot:WorldSlot)=SlotFiles(candidate(base(slot)),candidate(previous(slot)),exists(staged(slot)))
    fun open(slot:WorldSlot)=WorldSlots.inspect(slot,files(slot))

    private fun writeNew(path:Path,bytes:ByteArray) {
        FileChannel.open(path,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use { output ->
            val data=ByteBuffer.wrap(bytes)
            while(data.hasRemaining()) check(output.write(data)>0)
            output.force(true)
        }
    }

    /** Reserve names exclusively. A partial primary is never treated as a valid publication. */
    fun create(slot:WorldSlot,seed:String):SlotOpening {
        val planned=WorldSlots.draft(slot,files(slot),seed) ?: return open(slot)
        val staged=staged(slot)
        try {
            val bytes=planned.encode()
            writeNew(staged,bytes)
            if(candidate(staged).bytes?.contentEquals(bytes)!=true || exists(previous(slot))) return open(slot)
            // Android app data does not permit hard links. Never rename over, truncate or overwrite
            // an existing name. Keep the independent staged bytes until primary readback succeeds.
            writeNew(base(slot),bytes)
            val observed=candidate(base(slot)).bytes
            if(observed?.contentEquals(bytes)==true &&
                runCatching { Sandbox.decode(observed).seed==planned.seed }.getOrDefault(false)) {
                Files.delete(staged)
            }
        } catch(_:Exception) {
            // If creation or cleanup was interrupted, report candidate evidence as-is.
        }
        return open(slot)
    }
}
