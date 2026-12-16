package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.SurveyContour
import com.shamelessabyss.vesperwake.core.SurveyColumnLayout
import kotlin.math.min

/**
 * Non-interactive blueprint specimen: terrain panel plus two indexed signal strips.
 * All paths rebuild only on new immutable snapshot or size. No querying game/world state.
 */
internal class SurveyContourPainter {
    private val fill=Path()
    private val ground=Path()
    private val grid=Path()
    private val belts=Array(3){Path()}
    private val crust=Path()
    private val hush=Path()
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND
    }
    private val beltColors=intArrayOf(0xffc89879.toInt(),0xffac99d6.toInt(),0xff92bcae.toInt())
    private var cached:SurveyContour?=null
    private var width=0
    private var height=0

    /** Draw at the caller's current origin. Labels and accessibility belong to the parent view. */
    fun draw(c:Canvas,frame:SurveyContour,w:Int,h:Int) {
        if(!SurveyColumnLayout.drawable(w,h,frame.columns)) return
        if(cached!==frame || w!=width || h!=height) {
            rebuild(frame,w,h); cached=frame; width=w; height=h
        }
        val save=c.save()
        try {
            c.clipRect(0f,0f,w.toFloat(),h.toFloat())
            p.style=Paint.Style.FILL; p.color=0xff171321.toInt()
            c.drawRect(0f,0f,w.toFloat(),h.toFloat(),p)
            p.color=0xff292238.toInt(); c.drawPath(fill,p)
            p.style=Paint.Style.STROKE; p.strokeWidth=1f; p.color=0xff514661.toInt()
            c.drawPath(grid,p)
            p.strokeWidth=1.35f; p.color=0xffd7c8e8.toInt()
            c.drawPath(ground,p)
            p.strokeWidth=1.1f
            for(i in 0..2) {
                if(belts[i].isEmpty) continue
                p.color=beltColors[i]; c.drawPath(belts[i],p)
            }
            if(frame.hasShallow) {
                p.color=0xffffe1b1.toInt(); c.drawPath(crust,p)
            }
            if(frame.hasDeep) {
                p.color=0xffb9dce8.toInt(); c.drawPath(hush,p)
            }
        } finally { c.restoreToCount(save) }
    }

    private fun rebuild(frame:SurveyContour,w:Int,h:Int) {
        fill.rewind(); ground.rewind(); grid.rewind(); crust.rewind(); hush.rewind()
        for(i in 0..2) belts[i].rewind()
        val inset=SurveyColumnLayout.inset(w,h)
        val dx=(w-2f*inset)/frame.columns
        val terrainFloor=h*.63f
        val shallowLine=h*.753f
        val deepLine=h*.902f
        val markHalf=min(dx*.38f,h*.024f)
        for(row in 0..2) {
            val y=when(row) {0 -> terrainFloor; 1 -> shallowLine; else -> deepLine}
            grid.moveTo(inset,y); grid.lineTo(w-inset,y)
        }
        for(i in 0..4) {
            val x=inset+(w-2f*inset)*i/4f
            grid.moveTo(x,h*.13f); grid.lineTo(x,deepLine)
        }
        var runSize=0
        var startX=0f
        var lastX=0f
        var lastY=0f
        fun finishRun() {
            if(runSize>=2) {
                fill.lineTo(lastX,terrainFloor); fill.lineTo(startX,terrainFloor); fill.close()
            } else if(runSize==1) {
                ground.addCircle(lastX,lastY,min(1.9f,dx*.34f),Path.Direction.CW)
            }
            runSize=0
        }
        for(i in 0 until frame.columns) {
            if(!frame.sampled(i)) { finishRun(); continue }
            val x=inset+dx*(i+.5f)
            val y=h*(.22f+.34f*frame.height01(i))
            if(runSize==0) { startX=x; fill.moveTo(x,y); ground.moveTo(x,y) }
            else { fill.lineTo(x,y); ground.lineTo(x,y) }
            runSize++
            lastX=x; lastY=y
            // Grouped border swatches without adding draw calls per column.
            val beltIndex=frame.belt(i)
            val belt=belts[beltIndex]
            val by=h*.157f
            val tick=min(dx*.30f,h*.016f)
            belt.moveTo(x-dx*.42f,by+if(beltIndex==SurveyContour.CINDER) tick else 0f)
            if(beltIndex==SurveyContour.VERDANT) belt.lineTo(x,by+tick)
            belt.lineTo(x+dx*.42f,by-if(beltIndex==SurveyContour.CINDER) tick else 0f)
            val potential=frame.shallow(i)
            if(potential>0) {
                val rise=h*(.014f+.066f*potential/100f)
                crust.moveTo(x-markHalf,shallowLine-.10f*rise)
                crust.lineTo(x-.19f*markHalf,shallowLine-rise)
                crust.lineTo(x+.12f*markHalf,shallowLine-.48f*rise)
                crust.lineTo(x+markHalf,shallowLine-.22f*rise)
            }
            val deep=frame.deep(i)
            if(deep>0) {
                val rise=h*(.012f+.061f*deep/100f)
                hush.moveTo(x-markHalf,deepLine-rise)
                hush.quadTo(x,deepLine+rise*.20f,x+markHalf,deepLine-rise)
            }
        }
        finishRun()
    }
}
