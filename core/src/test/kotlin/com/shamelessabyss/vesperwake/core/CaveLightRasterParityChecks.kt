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
    val pulseLeft=lampX-8; val pulseTop=lampY-8; val pulseWidth=24; val pulseHeight=20
    val pulseCells=IntArray(pulseWidth*pulseHeight){i ->
        g.tile(pulseLeft+i%pulseWidth,pulseTop+i/pulseWidth).ordinal
    }
    val pulseRaster=FrameTerrainRaster(g,g.terrainEpoch,pulseLeft,pulseTop,pulseWidth,pulseHeight,pulseCells)
    val pulseWindow=CaveLightWindow(placedOnly=true)
    val still=pulseWindow.sampleWithRaster(g,pulseLeft,pulseTop,pulseWidth,pulseHeight,pulseRaster)
    val stillAgain=CaveLight.sample(g,pulseLeft,pulseTop,pulseWidth,pulseHeight,placedOnly=true,clockTicks=g.clockTicks)
    check(pulseWindow.sample(g,pulseLeft,pulseTop,pulseWidth,pulseHeight)===still)
    for(y in pulseTop until pulseTop+pulseHeight) for(x in pulseLeft until pulseLeft+pulseWidth)
        check(still.at(x,y)==stillAgain.at(x,y))
    val initialVisibility=ByteArray(pulseCells.size) { i ->
        OreVisibility.appearance(g,still,pulseLeft+i%pulseWidth,pulseTop+i/pulseWidth)
    }
    var visiblePulse=false
    repeat(4) {
        repeat(CaveLight.PULSE_TICK_BUCKET.toInt()) { g.tick() }
        val nextRaster=FrameTerrainRaster(g,g.terrainEpoch,pulseLeft,pulseTop,pulseWidth,pulseHeight,pulseCells)
        val pulsed=pulseWindow.sampleWithRaster(g,pulseLeft,pulseTop,pulseWidth,pulseHeight,nextRaster)
        check(pulsed!==still && pulseWindow.sample(g,pulseLeft,pulseTop,pulseWidth,pulseHeight)===pulsed)
        val direct=CaveLight.sample(g,pulseLeft,pulseTop,pulseWidth,pulseHeight,placedOnly=true,clockTicks=g.clockTicks)
        val rasterSample=CaveLight.sampleRaster(g,pulseLeft,pulseTop,pulseWidth,pulseHeight,nextRaster,true,emptyList(),clockTicks=g.clockTicks)
        val replayWorld=Sandbox.decode(g.encode())
        val replay=CaveLight.sample(replayWorld,pulseLeft,pulseTop,pulseWidth,pulseHeight,placedOnly=true,clockTicks=replayWorld.clockTicks)
        for(i in pulseCells.indices) {
            val x=pulseLeft+i%pulseWidth; val y=pulseTop+i/pulseWidth
            val level=pulsed.at(x,y)
            check(level in 0..CaveLight.LUMEN)
            check((level>0)==(still.at(x,y)>0))
            check(level==direct.at(x,y) && level==rasterSample.at(x,y) && level==replay.at(x,y))
            visiblePulse=visiblePulse || level!=still.at(x,y)
            check(OreVisibility.appearance(g,pulsed,x,y)==initialVisibility[i])
        }
        check(pulsed.at(lampX,lampY)==CaveLight.LUMEN)
    }
    check(visiblePulse)
    val old=FrameTerrainRaster(g,g.terrainEpoch,lampX,lampY,1,1,intArrayOf(Tile.LUMEN.ordinal))
    val cache=CaveLightWindow(placedOnly=true)
    check(cache.sampleWithRaster(g,lampX,lampY,1,1,old).at(lampX,lampY)==CaveLight.LUMEN)
    check(g.mine(lampX,lampY))
    check(runCatching{cache.sampleWithRaster(g,lampX,lampY,1,1,old)}.exceptionOrNull() is IllegalArgumentException)
    val new=FrameTerrainRaster(g,g.terrainEpoch,lampX,lampY,1,1,intArrayOf(Tile.AIR.ordinal))
    check(cache.sampleWithRaster(g,lampX,lampY,1,1,new).at(lampX,lampY)<CaveLight.LUMEN)
    println("Cave light raster parity: 12,708 cells in two lighting modes, exact halo-only reads; stale world/epoch and geometry refused")
}
