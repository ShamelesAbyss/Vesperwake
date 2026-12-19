package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkCaveLightRasterParity() {
    val bytes=Sandbox.begin(8).encode()
    val b=ByteBuffer.wrap(bytes).putInt(53,1)
    b.putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
    val g=Sandbox.decode(bytes)
    val lampX=2; val lampY=g.groundDatum(lampX)-2
    check(g.place(lampX,lampY,Tile.LUMEN) && g.isPlacedLumen(lampX,lampY))
    val wisp=WispEmitter(lampX+1,lampY-2)
    check(g.tile(wisp.x,wisp.y)==Tile.AIR)
    val emitters=listOf(wisp,wisp)
    for((width,height) in listOf(48 to 36,78 to 62,96 to 64)) {
        val left=-width/2; val top=-height/2+18
        val cells=IntArray(width*height){g.tile(left+it%width,top+it/width).ordinal}
        val raster=FrameTerrainRaster(g,g.terrainEpoch,left,top,width,height,cells)
        for(placedOnly in listOf(false,true)) {
            val direct=CaveLight.sample(g,left,top,width,height,placedOnly,emitters)
            var haloReads=0
            val sampled=CaveLight.sampleRaster(g,left,top,width,height,raster,placedOnly,emitters){x,y ->
                check(x !in left until left+width || y !in top until top+height)
                haloReads++; g.tile(x,y)
            }
            check(haloReads==(width+16)*(height+16)-width*height)
            val window=CaveLightWindow(placedOnly)
            val cached=window.sampleWithRaster(g,left,top,width,height,raster,emitters)
            check(window.sample(g,left,top,width,height,emitters)===cached)
            check(window.sampleWithRaster(g,left,top,width,height,raster,emitters)===cached)
            check(direct.at(lampX,lampY)==CaveLight.LUMEN)
            for(x in left until left+width) for(y in top until top+height)
                check(sampled.at(x,y)==direct.at(x,y) && cached.at(x,y)==direct.at(x,y))
            check(runCatching{window.sampleWithRaster(g,left+1,top,width,height,raster,emitters)}.exceptionOrNull() is IllegalArgumentException)
            check(runCatching{window.sampleWithRaster(Sandbox.decode(g.encode()),left,top,width,height,raster,emitters)}.exceptionOrNull() is IllegalArgumentException)
        }
    }
    val old=FrameTerrainRaster(g,g.terrainEpoch,lampX,lampY,1,1,intArrayOf(Tile.LUMEN.ordinal))
    val cache=CaveLightWindow(placedOnly=true)
    check(cache.sampleWithRaster(g,lampX,lampY,1,1,old).at(lampX,lampY)==CaveLight.LUMEN)
    check(g.mine(lampX,lampY))
    check(runCatching{cache.sampleWithRaster(g,lampX,lampY,1,1,old)}.exceptionOrNull() is IllegalArgumentException)
    val new=FrameTerrainRaster(g,g.terrainEpoch,lampX,lampY,1,1,intArrayOf(Tile.AIR.ordinal))
    check(cache.sampleWithRaster(g,lampX,lampY,1,1,new).at(lampX,lampY)<CaveLight.LUMEN)

    val bounded=FrameTerrainWindow()
    fun compareWindow(world:Sandbox,left:Int,top:Int,width:Int,height:Int):FrameTerrainRaster {
        val snapshot=bounded.sample(world,left,top,width,height)
        val directTiles=IntArray(width*height) { i ->
            world.tile(left+i%width,top+i/width).ordinal
        }
        check(snapshot.visibleCells().contentEquals(directTiles))
        val direct=CaveLight.sample(world,left,top,width,height,false,emitters)
        val rasterized=CaveLight.sampleRaster(world,left,top,width,height,snapshot,false,emitters)
        for(x in left until left+width) for(y in top until top+height)
            check(direct.at(x,y)==rasterized.at(x,y))
        return snapshot
    }
    val viewLeft=lampX-24;val viewTop=lampY-18
    val first=compareWindow(g,viewLeft,viewTop,48,36)
    check(bounded.sample(g,viewLeft,viewTop,48,36)===first)
    for(offset in -18..18 step 3) compareWindow(g,viewLeft+offset,viewTop+offset/2,48,36)
    val beforeEdit=compareWindow(g,viewLeft,viewTop,48,36)
    val editEpoch=g.terrainEpoch
    check(g.place(lampX,lampY,Tile.LUMEN))
    val receipt=g.terrainChangeSince(editEpoch)
    check(receipt?.cellCount==1 && receipt.cellX(0)==lampX && receipt.cellY(0)==lampY)
    compareWindow(g,viewLeft,viewTop,48,36)
    check(runCatching { CaveLight.sampleRaster(g,viewLeft,viewTop,48,36,beforeEdit,false,emitters) }
        .exceptionOrNull() is IllegalArgumentException)
    val twoEditsFrom=editEpoch
    check(g.mine(lampX,lampY))
    check(g.terrainChangeSince(twoEditsFrom)==null)
    compareWindow(g,viewLeft,viewTop,48,36) // missing contiguous history forces a full fill
    compareWindow(g,viewLeft,viewTop,64,40) // resize forces a full fill
    val replacement=Sandbox.decode(g.encode())
    compareWindow(replacement,viewLeft,viewTop,64,40) // world identity forces a full fill
    val halo=CaveLight.LUMEN
    for(left in listOf(Int.MIN_VALUE+halo,Int.MAX_VALUE-1-halo)) {
        val extreme=bounded.sample(g,left,0,1,1)
        check(extreme.visibleCells().single()==Tile.BEDROCK.ordinal)
        check(extreme.tileAtOrElse(left-halo,0){_,_->error("halo omitted")}==Tile.BEDROCK)
    }
    check(runCatching { bounded.sample(g,Int.MIN_VALUE+halo-1,0,1,1) }.exceptionOrNull() is IllegalArgumentException)
    check(runCatching { bounded.sample(g,Int.MAX_VALUE-halo,0,1,1) }.exceptionOrNull() is IllegalArgumentException)
    val hiddenOre=checkNotNull((-96..-1).firstNotNullOfOrNull { x ->
        (g.groundDatum(x)+3..120).firstOrNull { y ->
            g.tile(x,y)==Tile.LUMEN && !g.isPlacedLumen(x,y) &&
             g.tile(x-1,y)!=Tile.AIR && g.tile(x+1,y)!=Tile.AIR &&
             g.tile(x,y-1)!=Tile.AIR && g.tile(x,y+1)!=Tile.AIR
        }?.let { x to it }
    })
    val (hx,hy)=hiddenOre
    val left=hx+halo
    val pad=bounded.sample(g,left,hy,4,3)
    check(pad.tileAtOrElse(hx,hy){_,_->error("negative-X halo edge omitted")}==Tile.LUMEN)
    val edgeDirect=CaveLight.sample(g,left,hy,4,3,true)
    val edgeCached=CaveLight.sampleRaster(g,left,hy,4,3,pad,true,emptyList())
    check(OreVisibility.appearance(g,edgeCached,hx,hy)==OreVisibility.HIDDEN)
    for(y in hy until hy+3)for(x in left until left+4)check(edgeDirect.at(x,y)==edgeCached.at(x,y))
    println("Cave light raster parity: 12,708 direct cells, padded-window parity through chunk pans, single-edit patch, stale rejection, resize/replacement and missing-history fallback")
}
