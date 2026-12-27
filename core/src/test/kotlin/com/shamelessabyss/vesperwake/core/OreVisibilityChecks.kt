package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun main() {
    val air=Tile.AIR; val stone=Tile.STONE; val lumen=Tile.LUMEN
    fun row(wall:Boolean):(Int,Int)->Tile = { x,y -> when {
        y!=0 -> stone
        x==2 -> lumen
        x==0 || x==3 || (x==1 && !wall) -> air
        else -> stone
    } }
    for (wall in listOf(true,false)) {
        val tile=row(wall)
        val reach=CaveLight.sampleTiles(0,0,5,1,0,0,emits={_,_->false},tile=tile)
        check(OreVisibility.shown(2,0,false,tile,{_,_->false}) { x,y->reach.at(x,y)>0 }==!wall)
        check(reach.at(3,0)==0)
    }
    val tile=row(true)
    val lamp=CaveLight.sampleTiles(0,0,5,1,0,0,emits={x,y->x==2&&y==0},tile=tile)
    check(lamp.at(3,0)==7)
    check(OreVisibility.shown(2,0,false,tile,{x,y->x==3&&y==0},{_,_->false}))
    check(OreVisibility.shown(2,0,true,tile,{_,_->false},{_,_->false}))
    check(!OreVisibility.shown(2,0,false,tile,{_,_->false},{x,y->x==2&&y==0}))
    check(!OreVisibility.shown(2,0,false,{x,y->if(x==3&&y==-1) air else if(x==2&&y==0) lumen else stone},
        {_,_->true},{_,_->true}))
    check(!OreVisibility.shown(Int.MAX_VALUE,0,true,{_,_->error("out of bounds")},{_,_->true},{_,_->true}))
    fun appearance(placed:Boolean,exposed:Boolean)=OreVisibility.classify(2,0,placed,tile,
        { x,y -> exposed && x==3 && y==0 },{_,_->false})
    check(appearance(placed=false,exposed=false)==OreVisibility.HIDDEN)
    check(appearance(placed=false,exposed=true)==OreVisibility.NATURAL)
    check(appearance(placed=true,exposed=false)==OreVisibility.INSTALLED)
    check(OreVisibility.classify(1,0,true,tile,{_,_->true},{_,_->true})==OreVisibility.HIDDEN)
    checkContinentalLamps()
    println("ORE_VISIBILITY_PASS: blocked natural ore is camouflaged; placed, open and newly lit faces behave distinctly")
}

// A native journal with an installed lamp where Classic seed 8 would have natural ore.
private fun lampMirror(profile:Int):Sandbox {
    val base = Sandbox.begin(8).encode()
    val inner = base.copyOf(base.size + 9)
    base.copyInto(inner,70,61)
    ByteBuffer.wrap(inner).apply {
        position(57)
        putInt(1).putInt(0).putInt(15).put(Tile.LUMEN.ordinal.toByte())
        putInt(inner.size-4, CRC32().apply { update(inner,0,inner.size-4) }.value.toInt())
    }
    val slot = ByteArray(42 + inner.size + if (profile == 5) 8 else 0)
    ByteBuffer.wrap(slot).apply {
        putInt(0x56504331).putShort(1).putShort(profile.toShort())
        repeat(16) { put(1) }
        val tag = when(profile) { 5 -> 'U'.code; 4 -> 'C'.code; 3 -> 'W'.code; else -> 0 }
        putLong(8).put(0).put(tag.toByte()).putInt(inner.size).put(inner)
        if (profile == 5) putInt(0x57415931).putInt(0)
        putInt(CRC32().apply { update(slot,0,slot.size-4) }.value.toInt())
    }
    return Sandbox.decodeNativeSlotMirror(slot).apply { nativeContinental = true }
}

private class LampAuthority:NativeWorldAuthority {
    var epoch = 0L
    var lamps = 1L
    var inViewReads = 0
    override fun readSnapshot(outPose3:DoubleArray,outInv6:IntArray,outMeta4:LongArray):Int {
        outMeta4[1] = epoch
        outMeta4[3] = lamps
        return 0
    }
    override fun generatedElevation(x:Int) = 5
    override fun projectedTile(x:Int,y:Int):Tile {
        if (x in -1..5 && y in 14..16) inViewReads++
        return Tile.STONE
    }
    override fun workMine(tx:Int,ty:Int) = MineResult.MINED.ordinal
    override fun place(tx:Int,ty:Int,tileOrdinal:Int) = PlacementStatus.READY.ordinal
    override fun stepTick(moveAxis:Double,jumpPressed:Boolean,outPose3:DoubleArray,outMeta3:LongArray) = error("step")
    override fun craft(recipeOrdinal:Int,amount:Int) = error("craft")
    override fun craftPick() = error("craft")
    override fun buildCamp(x0:Int,y0:Int) = error("build")
    override fun buildSwitchback(x0:Int,y0:Int,dir:Int) = error("build")
    override fun pilotCut(tx:Int,ty:Int,dir:Int) = error("cut")
    override fun spendLumen() = error("spend")
    override fun encode() = error("A lamp observation must never serialize the world")
}

private fun checkContinentalLamps() {
    val classic = Sandbox.begin(8)
    classic.observeContinentalField(0,15,1,1,byteArrayOf(4))
    check(classic.tile(0,15) == Tile.LUMEN && !classic.isPlacedLumen(0,15))
    for (profile in 1..5) {
        val world = lampMirror(profile)
        val native = LampAuthority()
        world.nativeAuthority = native
        check(world.isPlacedLumen(0,15))
        if (profile < 4) {
            // Untagged projections on early slots cannot prove an installation.
            world.observeContinentalField(0,15,2,1,byteArrayOf(4,4))
            check(world.isPlacedLumen(0,15) && !world.isPlacedLumen(1,15))
            continue
        }
        // A Build Desk lift + placement leaves the count unchanged. Both low-bit
        // tile IDs still read Lumen, but the old installation is now buried ore.
        native.epoch += 2
        world.syncFromNativeSnapshot()
        val packed = ByteArray(42) { 27 }.also { it[8]=36; it[11]=4; it[12]=0 }
        val raster = FrameTerrainRaster(world,world.terrainEpoch,-1,14,7,3,IntArray(21) { packed[it].toInt() and 7 })
        val light = CaveLightWindow(placedOnly=true)
        fun sample() = light.sampleWithRaster(world,-1,14,7,3,raster)
        val prior = sample()
        world.observeContinentalField(-1,14,7,3,packed)
        val current = sample()
        check(current !== prior && current.at(0,15) == 0 && current.at(3,15) == CaveLight.LUMEN)
        check(current.at(4,15) > 0)
        packed.fill(0,21)
        world.observeContinentalField(-1,14,7,3,packed)
        check(sample() === current)
        packed.fill(0)
        check(OreVisibility.appearance(world,current,0,15) == OreVisibility.HIDDEN)
        check(OreVisibility.appearance(world,current,3,15) == OreVisibility.INSTALLED)
        check(native.inViewReads == 0)
        world.observeContinentalField(4,15,2,1,byteArrayOf(0,27))
        check(!world.isPlacedLumen(0,15) && world.isPlacedLumen(3,15))
        // A plain fallback containing two deposits cannot be two installed
        // lamps when the native snapshot confirms only one.
        world.observeContinentalField(0,15,4,1,byteArrayOf(4,3,3,4))
        check(!world.isPlacedLumen(0,15) && world.isPlacedLumen(3,15))
        world.observeContinentalField(0,15,4,1,byteArrayOf(36,27,27,4))
        native.epoch++
        native.lamps = 0
        check(world.workMine(3,15) == MineResult.MINED)
        check(!world.isPlacedLumen(3,15))
        check(world.appearanceTile(3,15) != Tile.LUMEN)
        native.epoch++
        native.lamps = 1
        check(world.place(0,15,Tile.LUMEN))
        check(world.isPlacedLumen(0,15) && !world.isPlacedLumen(3,15))
        native.epoch++
        check(world.place(1,15,Tile.LUMEN))
        check(!world.isPlacedLumen(1,15)) // Restoring natural ore did not increase the count.
        world.observeContinentalField(-127,-112,128,128,ByteArray(128*128).also { it[it.lastIndex]=4 })
        check(world.appearanceTile(-127,-112) == Tile.AIR && world.isPlacedLumen(0,15))
        for (bad in listOf(byteArrayOf(6),byteArrayOf(7),byteArrayOf(-1),byteArrayOf())) {
            world.observeContinentalField(0,15,1,1,bad)
            check(world.appearanceTile(0,15) == Tile.STONE)
        }
        world.observeContinentalField(0,0,Int.MAX_VALUE,1,byteArrayOf(4))
        world.nativeAuthority = null
        check(world.encodeOrNull() == null)
    }
}
