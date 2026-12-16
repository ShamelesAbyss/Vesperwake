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

    /** Publish a new complete file without overwriting any name. Interrupted bytes remain explicit. */
    fun create(slot:WorldSlot,seed:String):SlotOpening {
        val planned=WorldSlots.draft(slot,files(slot),seed) ?: return open(slot)
        val staged=staged(slot)
        try {
            FileChannel.open(staged,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use { output ->
                val bytes=ByteBuffer.wrap(planned.encode())
                while(bytes.hasRemaining()) check(output.write(bytes)>0)
                output.force(true)
            }
            // Hard-link publication is atomic and CREATE_NEW-like. No rename or fallback overwrites.
            Files.createLink(base(slot),staged)
            Files.delete(staged)
        } catch(_:Exception) {
            // If creation or cleanup was interrupted, report candidate evidence as-is.
        }
        return open(slot)
    }
}
