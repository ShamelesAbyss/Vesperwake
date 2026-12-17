package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.CaveLightWindow
import com.shamelessabyss.vesperwake.core.OreVisibility
import com.shamelessabyss.vesperwake.core.RasterIndex
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.Weather
import java.nio.ByteBuffer
import java.util.zip.CRC32

/** Static test-local seed-8 route at two actual rain-region columns; never writes app data. */
internal fun verifyWetLampBindingHostChecks():Boolean {
    val raw=Sandbox.begin(8L).encode()
    val edits=ByteBuffer.wrap(raw)
    check(edits.getInt(4)==3)
    // Explicit synthetic survey fixture: legal saved inventory and reachable sky position.
    // The only terrain edits below still use real Sandbox placement.
    edits.putDouble(16,95.5).putDouble(24,-16.0).putInt(49,1).putInt(53,1)
    fun atEpisode(bytes:ByteArray,episode:Long):Sandbox {
        val copy=bytes.copyOf()
        val encoded=ByteBuffer.wrap(copy)
        encoded.putLong(copy.size-13,episode*Sandbox.WEATHER_TICKS)
        val checksum=CRC32().apply { update(copy,0,copy.size-4) }.value
        encoded.putInt(copy.size-4,checksum.toInt())
        return Sandbox.decode(copy)
    }
    val wet=(0L..63L).asSequence().map{atEpisode(raw,it)}.first{
        it.weatherAt(95)==Weather.CLEAR && it.weatherAt(96)==Weather.RAIN
    }
    val left=94; val top=-17; val columns=5; val rows=4
    val lampX=96; val lampY=-16
    val lamp=(lampY-top)*columns+(lampX-left)
    fun raster(w:Sandbox)=IntArray(columns*rows) { i -> w.tile(left+i%columns,top+i/columns).ordinal }
    fun index(cells:IntArray)=RasterIndex.build(cells,columns,rows)
    fun appearances(w:Sandbox,cells:IntArray):ByteArray {
        val light=CaveLightWindow(placedOnly=true).sample(w,left,top,columns,rows)
        return ByteArray(cells.size) { i ->
            if(cells[i]==Tile.LUMEN.ordinal)
                OreVisibility.appearance(w,light,left+i%columns,top+i/columns) else OreVisibility.HIDDEN
        }
    }
    check(wet.place(lampX,lampY,Tile.LUMEN))
    val bare=raster(wet)
    val ores=appearances(wet,bare)
    val indexed=index(bare)
    val cache=VisibleRainLamps()
    val qualified=cache.read(wet,bare,ores,indexed,left,top,columns,true)
    check(qualified.contentEquals(intArrayOf(lamp))) { "Real local rain did not reach the installed lamp" }
    check(cache.read(wet,bare,ores,indexed,left,top,columns,true)===qualified) { "Stable frame rebuilt the sparse mask" }
    check(cache.read(wet,bare,ores,indexed,left,top,columns,false).isEmpty()) { "Reduced cosmetics retained a mask" }
    val placed=wet.encode()
    val dry=(0L..63L).asSequence().map{atEpisode(placed,it)}.first{
        it.weatherAt(95)==Weather.RAIN && it.weatherAt(96)==Weather.CLEAR
    }
    check(cache.read(dry,bare,ores,indexed,left,top,columns,true).isEmpty()) { "Player weather overrode the lamp's dry region" }
    val weatherReplay=Sandbox.decode(placed)
    check(cache.read(weatherReplay,bare,ores,indexed,left,top,columns,true).contentEquals(intArrayOf(lamp)))
    var ticks=0L
    while(weatherReplay.weatherAt(lampX)==Weather.RAIN && ticks<Sandbox.WEATHER_TICKS*32L) {
        weatherReplay.tick()
        ticks++
    }
    check(weatherReplay.weatherAt(lampX)==Weather.CLEAR)
    check(raster(weatherReplay).contentEquals(bare))
    check(cache.read(weatherReplay,bare,ores,indexed,left,top,columns,true).isEmpty()) { "Weather-only change left a cached mark" }
    check(cache.read(wet,bare,ores,indexed,left,top,columns,true).contentEquals(intArrayOf(lamp)))
    // Same VISIBLE raster and window; the actual roof lies one tile ABOVE that window.
    check(wet.place(96,-18,Tile.STONE))
    check(raster(wet).contentEquals(bare))
    check(96-left==2 && indexed.rainReaches(2,0))
    check(cache.read(wet,bare,ores,indexed,left,top,columns,true).isEmpty()) { "Offscreen roof was mistaken for sky" }
    return qualified.any { it==lamp }
}
