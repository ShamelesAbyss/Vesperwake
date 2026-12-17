package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.OreVisibility
import com.shamelessabyss.vesperwake.core.RainLampAccents
import com.shamelessabyss.vesperwake.core.RasterIndex
import com.shamelessabyss.vesperwake.core.Sandbox

/**
 * One world-lane cache for optional installed-lamp art. Arrays are immutable after publication.
 * The viewport index is a cheap rejection only; a clipped raster never proves sky exposure.
 */
internal class VisibleRainLamps {
    private var previousWorld:Sandbox?=null
    private var previousRaster:IntArray?=null
    private var previousEpoch=Long.MIN_VALUE
    private var previousEpisode=Long.MIN_VALUE
    private var previousLeft=0
    private var previousTop=0
    private var previousColumns=0
    private var previous=EMPTY

    fun read(world:Sandbox,raster:IntArray,oreAppearance:ByteArray,index:RasterIndex,
             left:Int,top:Int,cols:Int,enabled:Boolean):IntArray {
        if(!enabled || index.oreCount==0) return EMPTY
        val epoch=world.terrainEpoch
        val episode=world.clockTicks/Sandbox.WEATHER_TICKS
        if(previousWorld===world && previousRaster===raster && previousEpoch==epoch && previousEpisode==episode &&
            previousLeft==left && previousTop==top && previousColumns==cols) return previous
        var candidates:ArrayList<RainLampAccents.Cell>?=null
        for(ore in 0 until minOf(index.oreCount,MAX_INDEX_CHECKS)) {
            val i=index.oreIndex(ore)
            if(oreAppearance[i]!=OreVisibility.INSTALLED) continue
            val cx=i%cols; val cy=i/cols
            // No datum outside the visible raster is inferred from this fast prefilter.
            if(cy==0 || !index.rainReaches(cx,cy-1)) continue
            val list=candidates ?: ArrayList<RainLampAccents.Cell>(RainLampAccents.MAX_CANDIDATES).also { candidates=it }
            list.add(RainLampAccents.Cell(left+cx,top+cy))
            if(list.size>=RainLampAccents.MAX_CANDIDATES) break
        }
        val eligible=candidates?.let { RainLampAccents.sample(world,it) }
        previous=if(eligible.isNullOrEmpty()) EMPTY else IntArray(eligible.size) { p ->
            val cell=eligible[p]
            (cell.y-top)*cols+(cell.x-left)
        }
        previousWorld=world; previousRaster=raster; previousEpoch=epoch; previousEpisode=episode
        previousLeft=left; previousTop=top; previousColumns=cols
        return previous
    }
    companion object {
        // Hard cap on extra visible index lookups even in dense edited worlds.
        const val MAX_INDEX_CHECKS=48
        private val EMPTY=IntArray(0)
    }
}
