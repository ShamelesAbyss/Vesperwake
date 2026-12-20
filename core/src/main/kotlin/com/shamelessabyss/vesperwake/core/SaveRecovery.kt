package com.shamelessabyss.vesperwake.core

enum class SaveMode(val canWrite:Boolean,val notice:String?) {
    NORMAL(true,null),
    CONFLICT(false,"A backup is present. Original files kept; saving paused."),
    BACKUP(false,"Opened a valid backup. Original files kept; saving paused."),
    DAMAGED(false,"No valid save found. Original files kept; saving paused."),
    INTERRUPTED(false,"Interrupted save found. Original files kept; saving paused.")
}
data class SaveDecision(val world:Sandbox,val mode:SaveMode)
data class SaveCandidate(val exists:Boolean,val bytes:ByteArray?)

/** Non-writing validation. Read failures and over-size candidates stay distinct from absence. */
object SaveRecovery {
    fun choose(seed:Long,primary:SaveCandidate,backup:SaveCandidate,uncommitted:Boolean):SaveDecision {
        fun verify(value:SaveCandidate):Sandbox? = if(!value.exists) null else
            value.bytes?.let { runCatching { Sandbox.decodeNativeSlotMirror(it) }.getOrNull() }
        val committed=verify(primary)
        if(committed!=null) return SaveDecision(committed,if(backup.exists) SaveMode.CONFLICT else SaveMode.NORMAL)
        val previous=verify(backup)
        if(previous!=null) return SaveDecision(previous,SaveMode.BACKUP)
        return when {
            primary.exists || backup.exists -> SaveDecision(Sandbox.begin(seed),SaveMode.DAMAGED)
            uncommitted -> SaveDecision(Sandbox.begin(seed),SaveMode.INTERRUPTED)
            else -> SaveDecision(Sandbox.begin(seed),SaveMode.NORMAL)
        }
    }
}

