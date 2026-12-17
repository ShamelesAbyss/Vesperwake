package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.Biome
import com.shamelessabyss.vesperwake.core.CaveStrata
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.StrataWindow

/** Offscreen Android painter proof, distinct from a rendered gameplay screenshot. */
internal fun verifyCaveStrataCanvas() {
    val world=Sandbox.begin(0L)
    val slice=checkNotNull(StrataWindow().sample(world,16,1))
    val painter=CaveStrataPainter()
    val lowerDepth=slice.elevation(0)+CaveStrata.depth(2)
    for(unit in listOf(12,24,48)) {
        val bitmap=Bitmap.createBitmap(unit,2*unit,Bitmap.Config.ARGB_8888)
        try {
            val canvas=Canvas(bitmap)
            val before=canvas.saveCount
            painter.draw(canvas,slice,0f,(1-lowerDepth)*unit.toFloat(),unit.toFloat())
            check(canvas.saveCount==before)
            val x=unit/2
            val upper=CaveStrata.color(Biome.LANTERNFEN,1)
            val lower=CaveStrata.color(Biome.LANTERNFEN,2)
            check(bitmap.getPixel(x,x)==upper)
            check(bitmap.getPixel(x,unit+x)==lower)
            val changed=(unit until (unit+unit/2)).filter { bitmap.getPixel(x,it)!=lower }
            if(unit==12) check(changed.isEmpty()) else {
                check(changed.isNotEmpty())
                check(changed.all { ((it+.5)/unit-1) in 0.09..0.19 })
                check(changed.all { bitmap.getPixel(0,it)==lower })
            }
        } finally { bitmap.recycle() }
    }
}
