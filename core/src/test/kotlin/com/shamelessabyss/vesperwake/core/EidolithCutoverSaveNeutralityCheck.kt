// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator

fun main() {
    val scratch=Files.createTempDirectory("vesperwake-eidolith-cutover-")
    try {
        var count=0
        checkVesperAscensionSaveCompatibility { raw,portable ->
            checkFrozenCutover(Files.createDirectory(scratch.resolve("golden-${count++}")),raw,portable)
        }
        check(count==2)
        println("EIDOLITH_CUTOVER_SAVE_NEUTRAL_PASS: two frozen v0.0.2 saves, exact real slot files, fallback, mining and reopen")
    } finally {
        Files.walk(scratch).use { entries -> entries.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) } }
    }
}

private fun checkFrozenCutover(root:Path,original:ByteArray,portable:ByteArray) {
    fun verify(document:ByteArray)=PortableWorldSaveInput.read(ByteArrayInputStream(document))
    val source=verify(portable)
    check(source.seed==6L && source.saveVersion==3 && source.originalBytes().contentEquals(original))
    val worldSlot=WorldSlot.ONE
    val sibling=WorldSlot.TWO
    val saved=WorldSlot.THREE
    fun read(dir:SlotDirectory,slot:WorldSlot,expected:ByteArray):Sandbox {
        val files=dir.files(slot)
        check(files.primary.bytes?.contentEquals(expected)==true && !files.backup.exists && !files.uncommitted)
        return checkNotNull(dir.open(slot).world).also { check(it.encode().contentEquals(expected)) }
    }
    fun names(vararg slots:WorldSlot) {
        Files.list(root).use { files -> check(files.map { it.fileName.toString() }.toList().toSet()==slots.map { it.basename }.toSet()) }
    }
    val dir=SlotDirectory(root)
    for(slot in arrayOf(worldSlot,sibling)) check(dir.importPortable(slot,source).status==PortableImportStatus.IMPORTED)
    var player=read(dir,worldSlot,original)
    val stableArt=Any()
    val admission=EidolithChunkAdmission<Any>()
    val backend=EidolithLiveBackendAdmission(debug=true,providerPackaged=true,optedIn=true)
    val draft=checkNotNull(backend.begin(true))
    val (x,y)=kotlin.math.floor(player.x).toInt()-4 to kotlin.math.floor(player.y).toInt()+1
    fun descriptors(band:Int):IntArray=IntArray(64) { i ->
        val tile=player.tile(x+i%8,y+i/8+band*8)
        if(tile==Tile.AIR) -1 else PrismaAtlas.terrainId(tile.ordinal,0,0)
    }
    val first=descriptors(0); val next=descriptors(1)
    admission.activate(player,stableArt,1)
    val exact=checkNotNull(admission.request(0,first))
    val late=checkNotNull(admission.request(1,next))
    val image=Any() // Host admission witness, explicitly not actual GPU rendering.
    check(admission.publish(exact,image,first,PrismaAtlas.CHUNK_BYTES))
    check(backend.complete(draft,EidolithLiveBackendAdmission.InitResult.EXACT_INTEROP_WITNESS))
    check(admission.lookup(0,first)===image && backend.canUse(draft,true))
    check(PortableWorldSave.encode(player.encode()).contentEquals(portable))
    // Simulate a fresh owner/surface after Play/background and force unavailable fallback.
    backend.surfaceChanged(); admission.invalidate()
    val reopened=SlotDirectory(root)
    player=read(reopened,worldSlot,original)
    admission.activate(player,stableArt,2)
    check(!admission.publish(late,Any(),next,PrismaAtlas.CHUNK_BYTES))
    check(!backend.canUse(draft,true))
    val unavailable=checkNotNull(backend.begin(true))
    check(!backend.complete(unavailable,EidolithLiveBackendAdmission.InitResult.UNAVAILABLE))
    check(!backend.canUse(unavailable,true))
    read(reopened,sibling,original); names(worldSlot,sibling)

    val control=Sandbox.decode(original)
    repeat(48) { t ->
        val input=Input(moveAxis=if(t<12) .6 else if(t<24) -.6 else 0.0,jump=t in 5..12)
        player.tick(input); control.tick(input)
        check(player.encode().contentEquals(control.encode()))
    }
    val target=checkNotNull(arrayOf(0.0 to 1.0,-1.0 to .35,1.0 to .35,0.0 to -1.0).firstNotNullOfOrNull { (dx,dy)->
        ToolRay.trace(player.x,player.y,dx,dy,1.0,player::tile).mine?.takeIf {
            player.requiredMiningTicks(player.tile(it.x,it.y))>0
        }
    })
    val mined=player.tile(target.x,target.y)
    val old=player.count(mined)
    val effort=player.requiredMiningTicks(mined)
    repeat(effort) { i ->
        player.tick(); control.tick()
        val expected=if(i==effort-1) MineResult.MINED else MineResult.WORKING
        check(player.workMine(target.x,target.y)==expected && control.workMine(target.x,target.y)==expected)
        check(player.encode().contentEquals(control.encode()))
    }
    check(player.tile(target.x,target.y)==Tile.AIR && player.count(mined)==old+1)
    val changed=player.encode()
    check(!changed.contentEquals(original))
    check(reopened.importPortable(saved,verify(PortableWorldSave.encode(changed))).status==PortableImportStatus.IMPORTED)
    val finalDir=SlotDirectory(root)
    read(finalDir,saved,changed);read(finalDir,worldSlot,original);read(finalDir,sibling,original);names(worldSlot,sibling,saved)
}
