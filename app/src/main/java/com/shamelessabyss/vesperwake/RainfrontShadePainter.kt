package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.shamelessabyss.vesperwake.core.RainWindow
import com.shamelessabyss.vesperwake.core.RasterIndex

/** Static overcast haze, clipped to world-proved sky on the wet side of a visible front. */
internal class RainfrontShadePainter {
    private val silhouette=Path()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var priorWeather:RainWindow?=null
    private var priorTerrain:RasterIndex?=null
    private var priorRows=0
    private var gradientRows=0

    fun draw(canvas:Canvas,rain:RainWindow,index:RasterIndex,rows:Int,x:Float,y:Float,tile:Float):Boolean {
        if(!rain.mixed || !index.hasSkyEvidence || rows !in 1..128 ||
            !x.isFinite() || !y.isFinite() || !tile.isFinite() || tile<=0f) return false
        if(priorWeather!==rain || priorTerrain!==index || priorRows!=rows) {
            priorWeather=rain; priorTerrain=index; priorRows=rows
            silhouette.rewind()
            val fade=(rows*.43f).coerceAtLeast(1f)
            for(column in 0 until rain.width) {
                if(!rain.raining(column)) continue
                val shadeDepth=minOf(fade,index.skyDepth(column).toFloat())
                if(shadeDepth>0f)
                    silhouette.addRect(column.toFloat(),0f,column+1f,shadeDepth,Path.Direction.CW)
            }
            if(gradientRows!=rows) {
                gradientRows=rows
                paint.shader=LinearGradient(0f,0f,0f,fade,0x344e6473,0x004e6473,Shader.TileMode.CLAMP)
            }
        }
        if(silhouette.isEmpty) return false
        val saved=canvas.save()
        try {
            canvas.translate(x,y)
            canvas.scale(tile,tile)
            canvas.drawPath(silhouette,paint)
        } finally { canvas.restoreToCount(saved) }
        return true
    }
}
