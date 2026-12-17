package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32
import kotlin.math.floor

fun checkRecoveredPickProjection() {
    val earned=Sandbox.begin(8)
    val column=floor(earned.x).toInt()
    check(column==0 && !earned.ownsMossboundPick)
    fun mineBelow(t:Tile) {
        val target=checkNotNull(ToolRay.trace(earned.x,earned.y,0.0,1.0,1.0,earned::tile).mine)
        check(target.x==column && earned.tile(target.x,target.y)==t)
        val need=earned.requiredMiningTicks(t)
        repeat(need){i->
            check(earned.workMine(target.x,target.y)==if(i==need-1) MineResult.MINED else MineResult.WORKING)
            earned.tick()
        }
        repeat(20){earned.tick()}
    }
    repeat(20){earned.tick()}
    mineBelow(Tile.MOSS); repeat(4){mineBelow(Tile.EARTH)}
    repeat(2){check(earned.craft(Recipe.PRESS_STONE))}
    val stocked=earned.encode()
    check(earned.craftMossboundPick() && !earned.craftMossboundPick())
    val upgraded=earned.encode()

    fun crc(bytes:ByteArray) {
        ByteBuffer.wrap(bytes).putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    }
    fun prior(version:Int):ByteArray {
        check(ByteBuffer.wrap(stocked).getInt(4)==3)
        val bodyEnd=stocked.size-(if(version==1) 13 else 5)
        val old=stocked.copyOf(bodyEnd+4)
        ByteBuffer.wrap(old).putInt(4,version); crc(old)
        return old
    }
    fun assertViews(w:Sandbox,owned:Boolean) {
        val before=w.encode()
        check(w.ownsMossboundPick==owned)
        check(w.requiredMiningTicks(Tile.EARTH)==if(owned)3 else 5)
        val p=BackpackCatalog.read(w)
        check(p.equippedPick==if(owned) BackpackCatalog.Tool.MOSSBOUND_PICK else BackpackCatalog.Tool.FIELD_PICK)
        check(p.formula("mossbound-pick")?.status==if(owned) BackpackCatalog.Status.ALREADY_OWNED else BackpackCatalog.Status.READY)
        check(p.formula("mossbound-pick")?.maxBatch==if(owned)0 else 1)
        val inventory=PackEquipment.read(p)
        val expectedKeys=listOf("material.earth","material.moss","material.stone","material.lumen")
        check(inventory.materials.map{it.id.key}==expectedKeys)
        check(inventory.materials.map{it.count}==if(owned) listOf(0,0,0,0) else listOf(0,1,2,0))
        check(inventory.materials.all{it.capacity==Sandbox.MAX_EDITS && it.placeable})
        val effective=inventory.tools.single{it.role==PackEquipment.ToolRole.EFFECTIVE_IN_MINE}
        check(effective.id.key==if(owned) "tool.mossbound-pick" else "tool.field-pick")
        check(inventory.tools.any{it.role==PackEquipment.ToolRole.STARTER_REPLACED &&
            it.id==PackEquipment.ItemId.FIELD_PICK}==owned)
        check(inventory.tools.none{it.id==PackEquipment.ItemId.MOSSBOUND_PICK}==!owned)
        val cap=Sandbox.MAX_EDITS
        val fullView=PackEquipment.read(BackpackCatalog.fromStock(cap,cap,cap,cap,owned))
        check(fullView.materials.map{it.id.key}==expectedKeys &&
            fullView.materials.all{it.count==cap && it.capacity==cap} && fullView.tools==inventory.tools)
        for(selected in HotbarGlyph.entries) {
            val pack=FieldPack.read(PackSnapshot(w.count(Tile.EARTH),w.count(Tile.MOSS),w.count(Tile.STONE),
                w.count(Tile.LUMEN),w.ownsMossboundPick,selected))
            check(pack.hasMossboundPick==owned)
            check(pack.materials.associate{it.glyph to it.count}==
                if(owned) emptyMap() else mapOf(HotbarGlyph.MOSS to 1,HotbarGlyph.STONE to 2))
            check(pack.materials.count{it.selected}<=1)
        }
        check(before.contentEquals(w.encode()))
    }
    val dir=Files.createTempDirectory("vesper-pack-integrity")
    val slot=WorldSlot.ONE
    val p=dir.resolve(slot.basename)
    val b=dir.resolve(slot.basename+".bak")
    try {
        val slots=SlotDirectory(dir)
        for(version in 1..2) {
            val old=prior(version); Files.write(p,old)
            val opening=slots.open(slot)
            check(opening.state==SlotState.READY && opening.mayAutosave && opening.seed==8L)
            assertViews(checkNotNull(opening.world),false)
            check(Files.readAllBytes(p).contentEquals(old))
        }
        Files.write(p,upgraded)
        val committed=slots.open(slot)
        check(committed.state==SlotState.READY && committed.mayAutosave && committed.seed==8L)
        assertViews(checkNotNull(committed.world),true)
        check(Files.readAllBytes(p).contentEquals(upgraded))
        val damaged=upgraded.copyOf()
        damaged[damaged.size-5]=0 // Invalidate the checksum without changing the backup.
        Files.write(p,damaged); Files.write(b,upgraded)
        val recovered=slots.open(slot)
        check(recovered.state==SlotState.READ_ONLY && !recovered.mayAutosave && recovered.seed==8L)
        assertViews(checkNotNull(recovered.world),true)
        check(Files.readAllBytes(p).contentEquals(damaged) && Files.readAllBytes(b).contentEquals(upgraded))
        val old=prior(2); Files.write(p,old)
        val conflict=slots.open(slot)
        check(conflict.state==SlotState.READ_ONLY && !conflict.mayAutosave && conflict.seed==8L)
        assertViews(checkNotNull(conflict.world),false)
        check(Files.readAllBytes(p).contentEquals(old) && Files.readAllBytes(b).contentEquals(upgraded))
    } finally {
        Files.deleteIfExists(p); Files.deleteIfExists(b); Files.deleteIfExists(dir)
    }
    println("Earned Mossbound pick: natural input, v1/v2 stock, v3 retention, CRC recovery and conflict projections passed (typed stock, stable identities and one effective pick)")
}
