// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.SlotState
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.FileAlreadyExistsException
import java.security.MessageDigest

/** Owner preview only. All opening, evidence and writer calls belong to WorldLane. */
internal class EidolithFoldStore private constructor(private val root:Path) {
    enum class State { CREATED, REOPEN_COMMITTED, REOPEN_MATCHED_LAST_WRITE, REFUSED, WRITE_VERIFIED, WRITE_FAILED }
    data class Receipt(val state:State, val matchedWriteOrdinal:Long?=null)
    data class Open(val world:Sandbox?, val receipt:Receipt, val scope:Scope?=null)
    class Scope internal constructor()
    private val directory=SlotDirectory(root)
    private val base=root.resolve(WorldSlot.TWO.basename)
    private var ordinal=0L
    private var digest:ByteArray?=null
    // Opening a committed world establishes a baseline, never a verified write receipt.
    private var openedDigest:ByteArray?=null
    private var writer:Scope?=null
    private var allowed=false

    fun openNew():Open = synchronized(slotLock) { openLocked() }

    private fun openLocked():Open {
        // Mint a new write capability. Older Fields cannot replay a token to reopen.
        val scope=Scope()
        writer=scope
        allowed=false
        if(!safe()) return Open(null,Receipt(State.REFUSED))
        val before=directory.open(WorldSlot.TWO)
        if(before.state==SlotState.VACANT) {
            // A disappeared file must not turn a verified edit into a new world.
            if(digest!=null) return Open(null,Receipt(State.REFUSED))
            val result=directory.createWithReceipt(WorldSlot.TWO,SEED.toString()).opening
            if(result.state!=SlotState.READY || result.seed!=SEED) return Open(null,Receipt(State.REFUSED))
            val world=result.world ?: return Open(null,Receipt(State.REFUSED))
            openedDigest=hash(world.encode())
            allowed=true
            return Open(world,Receipt(State.CREATED),scope)
        }
        if(before.state!=SlotState.READY || before.seed!=SEED) return Open(null,Receipt(State.REFUSED))
        val world=before.world ?: return Open(null,Receipt(State.REFUSED))
        val current=hash(world.encode())
        val last=digest
        if(last!=null && !MessageDigest.isEqual(last,current)) {
            return Open(null,Receipt(State.REFUSED))
        }
        openedDigest=current
        allowed=true
        return Open(world,if(last==null) Receipt(State.REOPEN_COMMITTED) else Receipt(State.REOPEN_MATCHED_LAST_WRITE,ordinal),scope)
    }

    fun save(scope:Scope, world:Sandbox, write:(Path,ByteArray)->Unit):Receipt =
        synchronized(slotLock) { saveLocked(scope,world,write) }

    private fun saveLocked(scope:Scope, world:Sandbox, write:(Path,ByteArray)->Unit):Receipt {
        if(!allowed || writer!==scope || world.seed!=SEED || ordinal==Long.MAX_VALUE || !safe()) return Receipt(State.REFUSED)
        // Check the same SlotDirectory view, never trample interrupted/backup saves.
        val now=directory.open(WorldSlot.TWO)
        if(now.state!=SlotState.READY || now.seed!=SEED) return Receipt(State.REFUSED)
        val expected=digest
        val baseline=expected ?: openedDigest ?: return Receipt(State.REFUSED)
        if(now.world?.let { MessageDigest.isEqual(baseline,hash(it.encode())) }!=true) {
            allowed=false
            return Receipt(State.REFUSED)
        }
        return try {
            val bytes=world.encode()
            if(expected!=null && MessageDigest.isEqual(expected,hash(bytes))) {
                return Receipt(State.WRITE_VERIFIED,ordinal)
            }
            write(base,bytes)
            val observed=directory.open(WorldSlot.TWO)
            if(observed.state!=SlotState.READY || observed.world?.encode()?.contentEquals(bytes)!=true) Receipt(State.WRITE_FAILED)
            else {
                digest=hash(bytes)
                Receipt(State.WRITE_VERIFIED,++ordinal)
            }
        } catch(_:Exception) { Receipt(State.WRITE_FAILED) }
    }

    private fun safe():Boolean=Files.isDirectory(root,NOFOLLOW_LINKS) &&
        listOf(base,root.resolve(WorldSlot.TWO.basename+".new"),root.resolve(WorldSlot.TWO.basename+".bak")).all {
            Files.notExists(it,NOFOLLOW_LINKS) || Files.isRegularFile(it,NOFOLLOW_LINKS)
        }

    companion object {
        // Two Activity instances can have separate WorldLanes for the single preview slot.
        // Serialize the read/check/write sequence within this app process.
        private val slotLock=Any()
        const val APPLICATION_ID="com.shamelessabyss.vesperwake.preview.eidolithcandidate"
        private const val EXPEDITION_APPLICATION_ID="com.shamelessabyss.vesperwake.preview.eidolithexpedition5"
        const val SEED=8L
        const val NAMESPACE="eidolith-fold-test-v1"
        fun isExpeditionCandidate(debug:Boolean,packageName:String)=
            debug && BuildConfig.EIDOLITH_EXPEDITION_QA && packageName==EXPEDITION_APPLICATION_ID
        fun isCandidate(debug:Boolean,packageName:String)=
            (debug && packageName==APPLICATION_ID) || isExpeditionCandidate(debug,packageName)
        fun privateRoot(appFiles:Path):Path=appFiles.toAbsolutePath().normalize().resolve(NAMESPACE)
        fun admit(debug:Boolean, packageName:String, slot:WorldSlot, appFiles:Path):EidolithFoldStore? {
            if(!isCandidate(debug,packageName) || slot!=WorldSlot.TWO) return null
            val root=privateRoot(appFiles)
            return try {
                try { Files.createDirectory(root) } catch(_:FileAlreadyExistsException) { }
                EidolithFoldStore(root).takeIf { it.safe() }
            } catch(_:Exception) { null }
        }
        private fun hash(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
    }
}
