package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.BiomeSkyline

/** Static backdrop only; two reusable paths, no per-frame geometry or motion. */
internal class SkylinePainter {
    private val shapes=Array(2){Path()}
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private var cw=0
    private var ch=0
    private var cached:BiomeSkyline?=null
    fun draw(canvas:Canvas,w:Int,h:Int,biome:BiomeSkyline) {
        if(w<=0 || h<=0) return
        if(cached!=biome || cw!=w || ch!=h) {
            cw=w; ch=h; cached=biome
            for(layer in 0..1) {
                val path=shapes[layer]
                path.rewind()
                path.moveTo(0f,h.toFloat())
                val count=biome.points(layer)
                for(i in 0 until count) path.lineTo(w.toFloat()*i/(count-1),h*(biome.y(layer,i)-.16f))
                path.lineTo(w.toFloat(),h.toFloat())
                path.close()
            }
        }
        p.color=if(biome==BiomeSkyline.LANTERNFEN) 0x86574372.toInt() else 0x86507688.toInt()
        canvas.drawPath(shapes[0],p)
        p.color=if(biome==BiomeSkyline.LANTERNFEN) 0xdb302449.toInt() else 0xdb253c54.toInt()
        canvas.drawPath(shapes[1],p)
    }
}
