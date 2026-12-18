package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.MineResult
import com.shamelessabyss.vesperwake.core.Tile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

private fun modeledAtomicWrite(p:Path, bytes:ByteArray) {
    val stage=p.resolveSibling(p.fileName.toString()+".new")
    Files.write(stage,bytes)
    Files.move(stage,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
}

fun main(){
    val p=Files.createTempDirectory("eidolith-fold-persistence-host.")
    val stock=p.resolve(WorldSlot.TWO.basename)
    Files.writeString(stock,"untouched original")
    fun admit(root:Path=p)=checkNotNull(EidolithFoldStore.admit(true,EidolithFoldStore.APPLICATION_ID,WorldSlot.TWO,root))
    check(EidolithFoldStore.admit(false,EidolithFoldStore.APPLICATION_ID,WorldSlot.TWO,p)==null)
    check(EidolithFoldStore.admit(true,"com.shamelessabyss.vesperwake",WorldSlot.TWO,p)==null)
    check(EidolithFoldStore.admit(true,EidolithFoldStore.APPLICATION_ID,WorldSlot.LEGACY,p)==null)
    check(!Files.exists(p.resolve(EidolithFoldStore.NAMESPACE)))
    val store=admit()
    val created=store.openNew()
    check(created.receipt.state==EidolithFoldStore.State.CREATED)
    val world=checkNotNull(created.world)
    val first=checkNotNull(created.scope)
    val col=(-3..3).first { world.tile(it,world.groundElevation(it))==Tile.MOSS &&
        world.workMine(it,world.groundElevation(it))==MineResult.MINED }
    val row=world.groundElevation(col)
    check(world.tile(col,row)==Tile.AIR && world.count(Tile.MOSS)==1)
    check(store.save(EidolithFoldStore.Scope(),world,::modeledAtomicWrite).state==EidolithFoldStore.State.REFUSED)
    val saved=store.save(first,world,::modeledAtomicWrite)
    check(saved==EidolithFoldStore.Receipt(EidolithFoldStore.State.WRITE_VERIFIED,1))
    val restored=store.openNew()
    check(restored.receipt==EidolithFoldStore.Receipt(EidolithFoldStore.State.REOPEN_MATCHED_LAST_WRITE,1))
    val after=checkNotNull(restored.world)
    check(after.encode().contentEquals(world.encode()))
    check(after.tile(col,row)==Tile.AIR && after.count(Tile.MOSS)==1)
    check(store.save(first,world,::modeledAtomicWrite).state==EidolithFoldStore.State.REFUSED)
    check(admit().openNew().receipt.state==EidolithFoldStore.State.REOPEN_COMMITTED)
    val privateRoot=p.resolve(EidolithFoldStore.NAMESPACE)
    val pending=privateRoot.resolve(WorldSlot.TWO.basename+".new")
    Files.writeString(pending,"preserve uncommitted")
    check(store.openNew().receipt.state==EidolithFoldStore.State.REFUSED)
    check(Files.readString(pending)=="preserve uncommitted")
    Files.delete(pending)
    val privateBase=privateRoot.resolve(WorldSlot.TWO.basename)
    Files.delete(privateBase)
    check(store.openNew().receipt.state==EidolithFoldStore.State.REFUSED)
    check(!Files.exists(privateBase))
    Files.createSymbolicLink(privateBase,stock)
    check(EidolithFoldStore.admit(true,EidolithFoldStore.APPLICATION_ID,WorldSlot.TWO,p)==null)
    check(Files.readString(stock)=="untouched original")
    println("EIDOLITH_FOLD_PRIVATE_PERSISTENCE_HOST_PASS: exact package/slot, storage namespace, actual Moss edit/stock, recovery, scope, committed readback/reopen and symlink rejection")
}
