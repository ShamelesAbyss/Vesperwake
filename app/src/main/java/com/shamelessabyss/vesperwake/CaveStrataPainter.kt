package com.shamelessabyss.vesperwake
import com.shamelessabyss.vesperwake.core.StrataFoliation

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
    private val bedline=Path()
    private val foliation=Path()
    private val fossilRelief=CaveFossilRelief()
    private val foliationInk=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=StrataFoliation.INK }
    private val bedlineInk=Paint().apply {
        color=0x33787b93
        style=Paint.Style.STROKE
        strokeWidth=.06f
    }
    private var previous:StrataSlice?=null

    /** [originX] is the left column's screen x; [originY] is world row zero's screen y. */
    fun draw(canvas:Canvas,data:StrataSlice,originX:Float,originY:Float,tile:Float) {
        if(!originX.isFinite() || !originY.isFinite() || !tile.isFinite() || tile<1f) return
        val columns=data.columns; val firstColumn=data.first
        if(previous!==data) {
            previous=data
            for(path in shadows) path.rewind()
            bedline.rewind()
            foliation.rewind()
            fossilRelief.rewind()
            val deepEdge=CaveStrata.depth(2)
            for(i in 0 until columns) {
                val lineY=data.elevation(i)+deepEdge+.14f
                // A broken horizontal contour, never a vertical flash across level changes.
                val start=if(i>0 && data.elevation(i-1)==data.elevation(i)) i.toFloat() else i+.13f
                val end=if(i+1<columns && data.elevation(i+1)==data.elevation(i)) i+1f else i+.87f
                bedline.moveTo(start,lineY)
                bedline.lineTo(end,lineY)
                val worldColumn=firstColumn+i
                fossilRelief.append(i,worldColumn,data.elevation(i))
                for(band in 1..2) {
                    if(!StrataFoliation.visibleAt(worldColumn,band)) continue
                    val x=i+.5f
                    val y=data.elevation(i)+StrataFoliation.depth(worldColumn,band)
                    val width=StrataFoliation.halfWidth(worldColumn,band)
                    val tilt=StrataFoliation.tilt(worldColumn,band)
                    // Tapered fold in the strata, not a luminous collectible or a tile.
                    foliation.moveTo(x-width,y-tilt)
                    foliation.lineTo(x-width*.28f,y-.075f)
                    foliation.lineTo(x+width*.37f,y-.10f)
                    foliation.lineTo(x+width,y+tilt)
                    foliation.lineTo(x+width*.21f,y+.065f)
                    foliation.close()
                }
            }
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
            // This is background ink. Real solid tiles and fog/light layers still draw afterward.
            fossilRelief.draw(canvas,tile)
            if(tile>=StrataFoliation.MIN_TILE_PIXELS && !foliation.isEmpty)
                canvas.drawPath(foliation,foliationInk)
            if(tile>=14f && !bedline.isEmpty) canvas.drawPath(bedline,bedlineInk)
        } finally { canvas.restoreToCount(checkpoint) }
    }
}

