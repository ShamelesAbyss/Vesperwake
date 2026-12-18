// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.UUID

/** One path authority for both the slot index and the Android AtomicFile writer. */
internal class FieldSaveNamespace(private val root:Path, val ownerTrial:Boolean=false) {
    val slots=SlotDirectory(root)
    fun primary(slot:WorldSlot):Path=root.resolve(slot.basename)
}

/** Prepared only on the save/WorldLane worker. Authorization is retained in memory, never on disk. */
internal class EidolithOwnerFieldStorage(private val elapsedMs:()->Long) {
    companion object {
        const val PACKAGE="com.shamelessabyss.vesperwake.preview.eidolith"
        const val ACTION="com.shamelessabyss.vesperwake.preview.eidolith.action.OWNER_FIELD_TRIAL"
        const val TOKEN="com.shamelessabyss.vesperwake.preview.eidolith.extra.OWNER_FIELD_TRIAL"
        val SLOT=WorldSlot.TWO
        private const val SEED="8"
        private const val PREFIX="eidolith-owner-field-v1-"
        private const val LEASE_MS=30_000L

        fun permitted(debug:Boolean, fieldEnabled:Boolean, packageName:String):Boolean =
            debug && fieldEnabled && packageName==PACKAGE
    }

    internal class Prepared(
        internal val session:Any,
        internal val filesRoot:Path,
        internal val root:Path,
        internal val namespace:FieldSaveNamespace,
    ) { internal var issued=false }

    private class Pending(val prepared:Prepared,val token:String,val issued:Long)
    private val session=Any()
    private var pending:Pending?=null

    fun prepare(filesRoot:Path,debug:Boolean,fieldEnabled:Boolean,
                packageName:String,ownerConfirmed:Boolean):Prepared? {
        if(!ownerConfirmed || !permitted(debug,fieldEnabled,packageName)) return null
        return runCatching {
            val base=filesRoot.toRealPath()
            check(Files.isDirectory(base,LinkOption.NOFOLLOW_LINKS))
            // createTempDirectory reserves a new, random name; never inspect, reset,
            // migrate or remove an ordinary world or a prior trial.
            val isolated=Files.createTempDirectory(base,PREFIX)
            val namespace=FieldSaveNamespace(isolated,ownerTrial=true)
            val receipt=namespace.slots.createWithReceipt(SLOT,SEED)
            check(receipt.status==WorldCreationStatus.CREATED && receipt.opening.mayAutosave &&
                receipt.opening.seed==8L)
            Prepared(session,base,isolated,namespace)
        }.getOrNull()
    }

    /** Called by the future opt-in panel on main; a prepared fixture is issued at most once. */
    @Synchronized
    fun issue(prepared:Prepared,filesRoot:Path,debug:Boolean,
              fieldEnabled:Boolean,packageName:String):String? {
        if(!permitted(debug,fieldEnabled,packageName) || prepared.session!==session ||
            prepared.issued || !currentRoot(prepared,filesRoot)) return null
        val now=elapsedMs()
        val existing=pending
        if(existing!=null && now-existing.issued in 0..LEASE_MS) return null
        val token=UUID.randomUUID().toString()
        pending=Pending(prepared,token,now)
        prepared.issued=true
        return token
    }

    /**
     * An ordinary launch retains its exact original namespace. An invalid marked launch
     * has no namespace; callers must finish rather than falling back to a player's world.
     */
    @Synchronized
    fun resolve(filesRoot:Path,debug:Boolean,fieldEnabled:Boolean,packageName:String,
                marked:Boolean,token:String?):FieldSaveNamespace? {
        if(!marked) return FieldSaveNamespace(filesRoot)
        if(!permitted(debug,fieldEnabled,packageName)) return null
        val request=pending ?: return null
        if(token==null || request.token!=token) return null
        pending=null
        val age=elapsedMs()-request.issued
        if(age !in 0..LEASE_MS || !currentRoot(request.prepared,filesRoot)) return null
        return request.prepared.namespace
    }

    private fun currentRoot(prepared:Prepared,filesRoot:Path):Boolean = runCatching {
        filesRoot.toRealPath()==prepared.filesRoot &&
            prepared.root.parent==prepared.filesRoot &&
            prepared.root.fileName.toString().startsWith(PREFIX) &&
            Files.isDirectory(prepared.root,LinkOption.NOFOLLOW_LINKS) &&
            prepared.root.toRealPath()==prepared.root
    }.getOrDefault(false)
}
