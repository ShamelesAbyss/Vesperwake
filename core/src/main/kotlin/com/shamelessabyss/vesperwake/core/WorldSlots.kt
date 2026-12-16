package com.shamelessabyss.vesperwake.core

enum class WorldSlot(val displayName:String,val basename:String) {
    LEGACY("Original world","vesperwake-world-v1.bin"),
    ONE("World 1","vesperwake-world-slot-1.bin"),
    TWO("World 2","vesperwake-world-slot-2.bin"),
    THREE("World 3","vesperwake-world-slot-3.bin")
}
enum class SlotState { VACANT, READY, READ_ONLY, DAMAGED, INTERRUPTED }
data class SlotFiles(val primary:SaveCandidate,val backup:SaveCandidate,val uncommitted:Boolean) {
    val vacant get()=!primary.exists && !backup.exists && !uncommitted
}
data class SlotOpening(val slot:WorldSlot,val state:SlotState,val seed:Long?,val world:Sandbox?,val notice:String?) {
    val mayAutosave get()=state==SlotState.READY
}

object WorldSlots {
    /** ASCII signed decimal and exact signed 64-bit bounds. User text is never a filename. */
    fun parseSeed(input:String):Long? {
        if(input.isEmpty() || input.length>20) return null
        val i=if(input[0]=='-' || input[0]=='+') 1 else 0
        if(i==input.length || (i until input.length).any { input[it] !in '0'..'9' }) return null
        return input.toLongOrNull()
    }
    fun inspect(slot:WorldSlot,files:SlotFiles):SlotOpening {
        if(files.vacant) return SlotOpening(slot,SlotState.VACANT,null,null,null)
        val decision=SaveRecovery.choose(0L,files.primary,files.backup,files.uncommitted)
        return when(decision.mode) {
            SaveMode.NORMAL -> if(files.uncommitted)
                SlotOpening(slot,SlotState.READ_ONLY,decision.world.seed,decision.world,"Uncommitted file preserved. Saving paused.")
              else SlotOpening(slot,SlotState.READY,decision.world.seed,decision.world,null)
            SaveMode.CONFLICT,SaveMode.BACKUP -> SlotOpening(slot,SlotState.READ_ONLY,decision.world.seed,decision.world,decision.mode.notice)
            SaveMode.DAMAGED -> SlotOpening(slot,SlotState.DAMAGED,null,null,decision.mode.notice)
            SaveMode.INTERRUPTED -> SlotOpening(slot,SlotState.INTERRUPTED,null,null,decision.mode.notice)
        }
    }
    fun draft(slot:WorldSlot,files:SlotFiles,input:String):Sandbox? =
        if(slot==WorldSlot.LEGACY || !files.vacant) null else parseSeed(input)?.let(Sandbox::begin)
}
