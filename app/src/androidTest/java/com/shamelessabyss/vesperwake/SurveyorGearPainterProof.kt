package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.SurveyorGear

/** Detached original art comparison; state/ownership checks are in the actual host route. */
internal fun verifySurveyorGearPainter() {
    val art=FieldArt()
    repeat(2) { facing ->
        val left=facing==1
        fun draw(gear:SurveyorGear?):IntArray {
            val bitmap=Bitmap.createBitmap(160,160,Bitmap.Config.ARGB_8888)
            try {
                val canvas=Canvas(bitmap)
                val checkpoint=canvas.saveCount
                if(gear==null) art.surveyor(canvas,80f,80f,84f,left)
                else art.surveyor(canvas,80f,80f,84f,left,gear=gear)
                check(canvas.saveCount==checkpoint)
                return IntArray(160*160).also { bitmap.getPixels(it,0,160,0,0,160,160) }
            } finally { bitmap.recycle() }
        }
        val empty=draw(null)
        check(draw(SurveyorGear.EMPTY).contentEquals(empty))
        val prior=ArrayList<IntArray>()
        for(gear in SurveyorGear.entries) {
            if(gear==SurveyorGear.EMPTY) continue
            val actual=draw(gear)
            var changes=0
            for(i in actual.indices) if(actual[i]!=empty[i]) {
                val x=i%160
                val y=i/160
                check((if(left) x in 25..65 else x in 95..136) && y in 52..112) {
                    "Gear changed unrelated actor pixels at ($x,$y)"
                }
                changes++
            }
            check(changes>=30 && prior.none{it.contentEquals(actual)})
            prior.add(actual)
        }
    }
}
