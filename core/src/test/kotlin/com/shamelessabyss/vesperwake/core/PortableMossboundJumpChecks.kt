package com.shamelessabyss.vesperwake.core

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW
import kotlin.math.abs
import kotlin.math.floor

/** One real earned v3 tool and held-jump portable save, followed by identical mining. */
fun checkPortableMossboundJumpReplay() {
    val control=Sandbox.begin(6L)
    repeat(9){control.tick(Input(1))}
    val x=floor(control.x).toInt()
    check(x==-2 && !control.ownsMossboundPick)
    fun mine(w:Sandbox,y:Int,expected:Tile) {
        val target=ToolRay.Cell(x,y)
        check(w.tile(x,y)==expected)
        val work=w.requiredMiningTicks(expected)
        repeat(work){i->
            w.tick()
            check(ToolRay.trace(w.x,w.y,0.0,1.0,1.0,w::tile).mine==target)
            check(w.workMine(x,y)==if(i+1==work) MineResult.MINED else MineResult.WORKING)
        }
    }
    mine(control,8,Tile.MOSS)
    for(y in 9..12)mine(control,y,Tile.EARTH)
    check(control.craft(Recipe.PRESS_STONE,2) && control.craftMossboundPick())
    check(control.count(Tile.STONE)==0 && control.count(Tile.MOSS)==0 && control.requiredMiningTicks(Tile.STONE)==7)
    repeat(48){control.tick()}
    val grounded=control.y
    check(abs(grounded-(13-.72))<.01 && control.tile(x,13)==Tile.STONE)
    repeat(4){control.tick(Input(jump=true))}
    check(control.y<grounded-.5)
    val checkpoint=control.encode()
    val midJumpTick=control.clockTicks
    val temp=Files.createTempDirectory("vw-portable-pick-jump")
    val donorRoot=Files.createDirectory(temp.resolve("donor"))
    val recipientRoot=Files.createDirectory(temp.resolve("recipient"))
    val from=WorldSlot.LEGACY; val to=WorldSlot.THREE
    val donorPath=donorRoot.resolve(from.basename)
    val residentPath=recipientRoot.resolve(WorldSlot.ONE.basename)
    val recipientPath=recipientRoot.resolve(to.basename)
    val resident=Sandbox.begin(31L).encode()
    try {
        Files.write(donorPath,checkpoint,CREATE_NEW)
        Files.write(residentPath,resident,CREATE_NEW)
        val donor=SlotDirectory(donorRoot); val recipient=SlotDirectory(recipientRoot)
        val preview=checkNotNull(donor.previewPortableExport(from))
        check(preview.seed==6L && preview.origin==RecoveryCopyOrigin.COMMITTED_PRIMARY)
        val envelope=(donor.exportPortable(from,preview) as PortableExportResult.Exported).envelopeBytes()
        val parsed=ByteArrayInputStream(envelope).use{PortableWorldSaveInput.read(it)}
        check(parsed.saveVersion==3 && parsed.seed==6L && parsed.originalBytes().contentEquals(checkpoint))
        check(recipient.importPortable(to,parsed).status==PortableImportStatus.IMPORTED)
        val opening=recipient.open(to)
        val restored=checkNotNull(opening.world)
        check(opening.mayAutosave && restored.encode().contentEquals(checkpoint))
        check(restored.clockTicks==midJumpTick && restored.y==control.y && restored.ownsMossboundPick)
        check(BackpackCatalog.read(restored).equippedPick==BackpackCatalog.Tool.MOSSBOUND_PICK)
        check(restored.requiredMiningTicks(Tile.STONE)==7 && restored.count(Tile.STONE)==0)
        var landedAt=-1
        repeat(55){i->
            val input=Input(jump=true)
            restored.tick(input); control.tick(input)
            check(restored.encode().contentEquals(control.encode()))
            if(landedAt<0 && abs(restored.y-grounded)<.01) landedAt=i
            if(landedAt>=0)check(abs(restored.y-grounded)<.01)
        }
        check(landedAt in 1..45)
        val stone=ToolRay.Cell(x,13)
        repeat(7){i->
            control.tick(); restored.tick()
            fun stroke(w:Sandbox):MineResult {
                check(ToolRay.trace(w.x,w.y,0.0,1.0,1.0,w::tile).mine==stone)
                return w.workMine(stone.x,stone.y)
            }
            val status=if(i==6) MineResult.MINED else MineResult.WORKING
            check(stroke(control)==status && stroke(restored)==status)
            check(restored.count(Tile.STONE)==if(i==6)1 else 0)
            check(restored.encode().contentEquals(control.encode()))
        }
        check(restored.tile(stone.x,stone.y)==Tile.AIR)
        check(Files.readAllBytes(donorPath).contentEquals(checkpoint))
        check(Files.readAllBytes(recipientPath).contentEquals(checkpoint))
        check(Files.readAllBytes(residentPath).contentEquals(resident))
        check(Files.list(donorRoot).use{it.count()}==1L && Files.list(recipientRoot).use{it.count()}==2L)
        println("PORTABLE_MOSSBOUND_JUMP_PASS: v3 tick=$midJumpTick, held jump landed at replay step ${landedAt+1}; 7-tick Stone and 62 exact ticks, donor/sibling unchanged")
    } finally {
        for(dir in listOf(donorRoot,recipientRoot)){
            Files.newDirectoryStream(dir).use{it.forEach{file->Files.deleteIfExists(file)}}
            Files.deleteIfExists(dir)
        }
        Files.deleteIfExists(temp)
    }
}

