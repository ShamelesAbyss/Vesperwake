package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.LivingWorldDescriptor
import com.shamelessabyss.vesperwake.core.LivingWorldPlan
import com.shamelessabyss.vesperwake.core.RegionAnomalies
import com.shamelessabyss.vesperwake.core.SurveyContour
import com.shamelessabyss.vesperwake.core.SurveyTransect

/** Optional native offscreen check. No Activity, save state or game screenshot involved. */
internal fun assertSurveyContourHoles() {
    val plan=LivingWorldPlan(LivingWorldDescriptor(LivingWorldDescriptor.Size.TINY,42),
        anomalyMode=RegionAnomalies.Mode.GLASSBLIGHT)
    val resolution=SurveyTransect.Resolution.FIELD_48
    val survey=SurveyTransect(plan,resolution)
    val sparse=SurveyContour.fromColumns(resolution,survey.slice(0,2),-19,37)
    val settled=SurveyContour.fromColumns(resolution,survey.slice(0,48),-19,37)
    check(settled.hasShallow && !settled.hasDeep)
    val painter=SurveyContourPainter()
    val width=480; val height=220
    val canvasBitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
    try {
        fun middleFillCount(frame:SurveyContour):Int {
            painter.draw(Canvas(canvasBitmap),frame,width,height)
            var cells=0
            for(y in height*3/10 until height*61/100) for(x in width/4 until width*3/4) {
                if(canvasBitmap.getPixel(x,y)==0xff292238.toInt()) cells++
            }
            return cells
        }
        check(middleFillCount(sparse)==0) { "Drew invented terrain between unsampled endpoints" }
        check(middleFillCount(settled)>300) { "Full data did not draw a central terrain contour" }
    } finally { canvasBitmap.recycle() }
}
