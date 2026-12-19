package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.SurveyorGear
import com.shamelessabyss.vesperwake.core.SurveyorGearMotion

/** Draws and subtly poses an already-held item in the original local actor transform. */
internal class SurveyorHeldGearPainter {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private val pickHead=Path().apply {
        moveTo(.302f,-.235f); quadTo(.410f,-.326f,.540f,-.243f)
        quadTo(.610f,-.196f,.632f,-.110f)
        quadTo(.540f,-.209f,.438f,-.192f)
        quadTo(.371f,-.222f,.302f,-.235f); close()
    }
    private val mossWrap=Path().apply {
        moveTo(.386f,-.125f); quadTo(.430f,-.174f,.482f,-.147f)
        quadTo(.474f,-.082f,.416f,-.055f); close()
    }
    private val heldBlock=Path().apply {
        moveTo(.330f,-.116f); lineTo(.470f,-.145f); lineTo(.568f,-.105f)
        lineTo(.558f,.040f); lineTo(.417f,.099f); lineTo(.322f,.051f); close()
    }

    /** Motion is renderer-interpolated; the hand pivot and all item geometry remain local to the actor. */
    fun draw(c:Canvas,gear:SurveyorGear,stride:Float=0f,tuck:Float=0f,moving:Boolean=false,
        mining:Boolean=false,animate:Boolean=false) {
        if(gear==SurveyorGear.EMPTY) return
        val offset=SurveyorGearMotion.verticalOffset(stride,tuck,moving,mining,animate)
        val rotation=SurveyorGearMotion.rotationDegrees(stride,tuck,moving,mining,animate)
        val checkpoint=c.save()
        try {
            c.translate(0f,offset)
            c.rotate(rotation,.245f,.112f)
            when(gear) {
                SurveyorGear.EMPTY -> return
                SurveyorGear.FIELD_PICK,SurveyorGear.MOSSBOUND_PICK -> {
                    val mossbound=gear==SurveyorGear.MOSSBOUND_PICK
                    paint.style=Paint.Style.STROKE
                    paint.strokeCap=Paint.Cap.ROUND
                    paint.strokeWidth=.044f
                    paint.color=if(mossbound) 0xff596455.toInt() else 0xffad8568.toInt()
                    c.drawLine(.257f,.148f,.468f,-.231f,paint)
                    paint.style=Paint.Style.FILL
                    paint.color=if(mossbound) 0xffa2d6ad.toInt() else 0xffb5bcd4.toInt()
                    c.drawPath(pickHead,paint)
                    if(mossbound) {
                        paint.color=0xff65b68e.toInt()
                        c.drawPath(mossWrap,paint)
                    }
                }
                SurveyorGear.EARTH,SurveyorGear.MOSS,SurveyorGear.STONE,SurveyorGear.LUMEN -> {
                    paint.style=Paint.Style.FILL
                    paint.color=when(gear) {
                        SurveyorGear.EARTH -> 0xffaf7879.toInt()
                        SurveyorGear.MOSS -> 0xff719b77.toInt()
                        SurveyorGear.STONE -> 0xff888baa.toInt()
                        SurveyorGear.LUMEN -> 0xffb591e8.toInt()
                        else -> error("item is not a building material")
                    }
                    c.drawPath(heldBlock,paint)
                    paint.color=when(gear) {
                        SurveyorGear.EARTH -> 0xffd29c94.toInt()
                        SurveyorGear.MOSS -> 0xffbcdf9f.toInt()
                        SurveyorGear.STONE -> 0xffafb4d4.toInt()
                        SurveyorGear.LUMEN -> 0xffe3c3fa.toInt()
                        else -> error("item is not a building material")
                    }
                    path.rewind()
                    path.moveTo(.330f,-.116f); path.lineTo(.470f,-.145f)
                    path.lineTo(.568f,-.105f); path.lineTo(.428f,-.057f); path.close()
                    c.drawPath(path,paint)
                }
            }
        } finally {
            c.restoreToCount(checkpoint)
        }
        // Keep the hand in front of the moving item at the stable anchor.
        paint.style=Paint.Style.FILL
        paint.color=0xffdbc0b1.toInt()
        c.drawCircle(.245f,.112f,.051f,paint)
    }
}
