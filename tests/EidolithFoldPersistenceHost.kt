package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.MineResult
import com.shamelessabyss.vesperwake.core.Tile
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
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
    // Both snapshots mine the same block. Exactly one may claim the write.
    val pool=Executors.newFixedThreadPool(2)
    try {
        repeat(8) {
            val root=Files.createDirectory(p.resolve("race-$it"))
            val start=CyclicBarrier(2)
            val attempts=List(2) {
                val participant=admit(root)
                val opening=participant.openNew()
                val snapshot=checkNotNull(opening.world)
                val x=(-3..3).first { snapshot.tile(it,snapshot.groundElevation(it))==Tile.MOSS &&
                    snapshot.workMine(it,snapshot.groundElevation(it))==MineResult.MINED }
                check(snapshot.tile(x,snapshot.groundElevation(x))==Tile.AIR)
                pool.submit<EidolithFoldStore.State> {
                    start.await(10,TimeUnit.SECONDS)
                    participant.save(checkNotNull(opening.scope),snapshot,::modeledAtomicWrite).state
                }
            }
            val states=attempts.map { it.get(20,TimeUnit.SECONDS) }
            check(states.toSet()==setOf(EidolithFoldStore.State.WRITE_VERIFIED,EidolithFoldStore.State.REFUSED))
            check(checkNotNull(admit(root).openNew().world).count(Tile.MOSS)==1)
        }
    } finally {
        pool.shutdownNow()
    }
    val store=admit()
    val created=store.openNew()
    val other=admit()
    val stale=other.openNew()
    check(stale.receipt.state==EidolithFoldStore.State.REOPEN_COMMITTED)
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
    // The other store has not written yet. Its older snapshot must not erase the mine.
    var called=false
    val conflict=other.save(checkNotNull(stale.scope),checkNotNull(stale.world)) { path, bytes ->
        called=true
        modeledAtomicWrite(path,bytes)
    }
    check(!called && conflict.state==EidolithFoldStore.State.REFUSED) { "stale writer ran: $called, $conflict" }
    val refreshed=other.openNew()
    check(refreshed.receipt.state==EidolithFoldStore.State.REOPEN_COMMITTED)
    check(checkNotNull(refreshed.world).count(Tile.MOSS)==1)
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
