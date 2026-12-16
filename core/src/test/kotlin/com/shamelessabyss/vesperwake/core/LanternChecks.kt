package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkLantern() {
    fun scene(gap:Boolean)=CaveLight.sampleTiles(-2,-2,11,11,999,999) { x,y ->
        when {
            x==0 && y==0 -> Tile.LUMEN
            x==1 && !(gap && y==2) -> Tile.STONE
            else -> Tile.AIR
        }
    }
    val closed=scene(false)
    check(closed.at(0,0)==8 && closed.at(0,1)==7 && closed.at(1,0)==0 && closed.at(2,0)==0)
    check(scene(true).at(2,0)==2)
    val halo=CaveLight.sampleTiles(0,0,1,1,999,999) { x,y -> if(x==-4 && y==0) Tile.LUMEN else Tile.AIR }
    check(halo.at(0,0)==4 && halo.at(-1,0)==0)
    val player=CaveLight.sampleTiles(-5,-5,11,11,0,0) { _,_ -> Tile.AIR }
    check(player.at(0,0)==4 && player.at(3,0)==1 && player.at(4,0)==0)
    check(runCatching { CaveLight.sampleTiles(Int.MIN_VALUE,0,1,1,0,0) { _,_ -> Tile.AIR } }.isFailure)
    for(seed in 1L..32L) {
        val encoded=Sandbox(seed).encode()
        val b=ByteBuffer.wrap(encoded);b.putInt(53,1)
        b.putInt(encoded.size-4,CRC32().apply { update(encoded,0,encoded.size-4) }.value.toInt())
        val world=Sandbox.decode(encoded)
        val y=(1..20).first { world.tile(2,it)==Tile.MOSS }-2
        check(world.place(2,y,Tile.LUMEN))
        val lit=CaveLight.sample(world,-4,y-4,16,12)
        val restored=CaveLight.sample(Sandbox.decode(world.encode()),-4,y-4,16,12)
        check(lit.at(2,y)==8)
        for(tx in -4..11) for(ty in y-4..y+7) check(lit.at(tx,ty)==restored.at(tx,ty))
        check(world.mine(2,y)); check(CaveLight.sample(world,-4,y-4,16,12).at(2,y)<8)
    }
    val fen=Biome.LANTERNFEN; val steppe=Biome.VITRIAL_STEPPE
    check(RegionClimate.at(-97)==steppe && RegionClimate.at(-96)==fen)
    check(RegionClimate.at(-1)==fen && RegionClimate.at(0)==fen && RegionClimate.at(95)==fen && RegionClimate.at(96)==steppe)
    check(RegionClimate.at(287)==steppe && RegionClimate.at(288)==fen)
    check((0..4).count(fen::rainForRoll)==3 && (0..4).count(steppe::rainForRoll)==1)
    check(!fen.isGrowthTick(0) && fen.isGrowthTick(60) && !steppe.isGrowthTick(60))
    check(fen.isGrowthTick(240) && steppe.isGrowthTick(240))
    println("Cave light: occlusion, doorway, source halo/removal, player glow and 32 save replays passed; two climate belt boundaries checked")
}
