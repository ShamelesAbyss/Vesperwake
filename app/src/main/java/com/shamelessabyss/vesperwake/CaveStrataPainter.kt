package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.Biome
import com.shamelessabyss.vesperwake.core.CaveStrata
import com.shamelessabyss.vesperwake.core.RegionClimate
import com.shamelessabyss.vesperwake.core.StrataSlice

/** Draw after sky/skyline and before tiles and lighting. Only underground bands are painted. */
internal class CaveStrataPainter {
    private val p=Paint() // no AA: adjacent strata must not leave translucent seams
    private val shadows=Array(Biome.entries.size * CaveStrata.BANDS){Path()}
    private var previous:StrataSlice?=null

    /** [originX] is the left column's screen x; [originY] is world row zero's screen y. */
    fun draw(canvas:Canvas,data:StrataSlice,originX:Float,originY:Float,tile:Float) {
        if(!originX.isFinite() || !originY.isFinite() || !tile.isFinite() || tile<1f) return
        val columns=data.columns; val firstColumn=data.first
        if(previous!==data) {
            previous=data
            for(path in shadows) path.rewind()
            var a=0
            while(a<columns) {
                val biome=RegionClimate.at(firstColumn+a)
                var b=a+1
                while(b<columns && RegionClimate.at(firstColumn+b)==biome) b++
                for(band in 0 until CaveStrata.BANDS) {
                    val top=CaveStrata.depth(band)
                    val floor=CaveStrata.depth(band+1)
                    val path=shadows[biome.ordinal*CaveStrata.BANDS+band]
                    path.moveTo(a.toFloat(),(data.elevation(a)+top).toFloat())
                    for(i in a until b) {
                        if(i>a) path.lineTo(i.toFloat(),(data.elevation(i)+top).toFloat())
                        path.lineTo((i+1).toFloat(),(data.elevation(i)+top).toFloat())
                    }
                    for(i in b-1 downTo a) {
                        path.lineTo((i+1).toFloat(),(data.elevation(i)+floor).toFloat())
                        path.lineTo(i.toFloat(),(data.elevation(i)+floor).toFloat())
                    }
                    path.close()
                }
                a=b
            }
        }
        val checkpoint=canvas.save()
        try {
            canvas.translate(originX,originY)
            canvas.scale(tile,tile)
            for(b in Biome.entries.indices) for(band in 0 until CaveStrata.BANDS) {
                val biome=Biome.entries[b]
                val path=shadows[biome.ordinal*CaveStrata.BANDS+band]
                if(path.isEmpty) continue
                p.color=CaveStrata.color(biome,band)
                canvas.drawPath(path,p)
            }
        } finally { canvas.restoreToCount(checkpoint) }
    }
}
