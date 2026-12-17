package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

fun checkInstalledLampFastPath() {
    val ore=Sandbox.begin(8)
    check(ore.tile(0,15)==Tile.LUMEN && !ore.isPlacedLumen(0,15) && !ore.hasInstalledLumen)
    fun stamp(bytes:ByteArray) {
        ByteBuffer.wrap(bytes).putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    }
    val raw=Sandbox.begin(7).encode()
    ByteBuffer.wrap(raw).putInt(53,2).putLong(raw.size-13,Sandbox.DAY_TICKS/2)
    stamp(raw)
    var world=Sandbox.decode(raw)
    fun parity() {
        val x=floor(world.x).toInt(); val y=floor(world.y).toInt()
        val moth=MirrorMoths.sample(world.seed,world.clockTicks,world.dayPhase,x,y,
            world::weatherAt,world::isPlacedLumen,world::tile)
        val bearing=BeaconBearing.around(x,y,world::isPlacedLumen)
        check(MirrorMoths.nearby(world)==moth)
        check(BeaconBearing.sample(world)==bearing && BeaconBearing.observe(world)?.hint==bearing)
    }
    check(world.dayPhase==.5 && !world.hasInstalledLumen); parity()
    val y=world.groundDatum(2)-2
    check(world.place(2,y,Tile.LUMEN) && world.place(3,y,Tile.LUMEN) && world.hasInstalledLumen)
    val placed=world.encode()
    for(version in 1..3) {
        val prior=placed.copyOf(placed.size-when(version){1->9;2->1;else->0})
        ByteBuffer.wrap(prior).putInt(4,version); stamp(prior)
        val reopened=Sandbox.decode(prior)
        check(reopened.hasInstalledLumen && reopened.isPlacedLumen(2,y) && reopened.isPlacedLumen(3,y))
    }
    world=Sandbox.decode(placed)
    check(BeaconBearing.observe(world)!=null && MirrorMoths.nearby(world).isNotEmpty()); parity()
    fun remove(x:Int) {
        val ticks=world.requiredMiningTicks(Tile.LUMEN)
        repeat(ticks){i->
            check(world.workMine(x,y)==if(i+1==ticks)MineResult.MINED else MineResult.WORKING)
            world.tick()
        }
    }
    remove(2); check(world.hasInstalledLumen && world.isPlacedLumen(3,y)); parity()
    remove(3); check(!world.hasInstalledLumen && world.dayPhase in .44.. .66); parity()
    val gone=world.encode(); world=Sandbox.decode(gone)
    check(!world.hasInstalledLumen && world.encode().contentEquals(gone)); parity()
    var calls=0
    check(MirrorMoths.sample(7,7200,.5,0,0,{Weather.CLEAR},{_,_->calls++;false},{_,_->error("No lamp")}).isEmpty())
    check(calls==221)
    println("Installed-lamp fast exit: natural ore excluded, v1-v3 ledger count, two-to-zero lifecycle; no-lamp dusk avoids 221 membership checks")
}
