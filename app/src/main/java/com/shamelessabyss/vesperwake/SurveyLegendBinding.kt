package com.shamelessabyss.vesperwake

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.SurveyColumnCursor
import com.shamelessabyss.vesperwake.core.SurveyContour

/**
 * Caller owns layout and gesture arbitration. Call [selectAt] only for a confirmed
 * tap in the specimen, not for drag/move or a shared production gesture surface.
 */
internal class SurveyLegendBinding(
    private val cursor:SurveyColumnCursor,
    private val status:TextView,
    private val previous:Button,
    private val next:Button,
    private val onSelection: (Int?)->Unit={},
) {
    init {
        previous.text="Previous sample"
        next.text="Next sample"
        previous.setOnClickListener { step(SurveyColumnCursor.Step.LEFT) }
        next.setOnClickListener { step(SurveyColumnCursor.Step.RIGHT) }
        status.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        render()
    }
    fun selectAt(x:Float,width:Int,height:Int):Boolean {
        if(!cursor.touch(x,width,height)) return false
        render(); return true
    }
    fun onKey(event:KeyEvent):Boolean {
        if(event.action!=KeyEvent.ACTION_DOWN || !event.hasNoModifiers()) return false
        val direction=when(event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT->SurveyColumnCursor.Step.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT->SurveyColumnCursor.Step.RIGHT
            KeyEvent.KEYCODE_MOVE_HOME->SurveyColumnCursor.Step.FIRST
            KeyEvent.KEYCODE_MOVE_END->SurveyColumnCursor.Step.LAST
            else->return false
        }
        return step(direction)
    }
    private fun step(step:SurveyColumnCursor.Step):Boolean {
        if(!cursor.move(step)) return false
        render(); return true
    }
    private fun render() {
        val canPrevious=cursor.has(SurveyColumnCursor.Step.LEFT)
        val canNext=cursor.has(SurveyColumnCursor.Step.RIGHT)
        // A D-pad or keyboard move to the end of the evidence must leave navigation reachable.
        // Touch-mode clicks do not request input focus; never request accessibility focus here.
        if(!canPrevious && canNext && previous.isFocused && !previous.isInTouchMode) {
            next.isEnabled=true
            next.requestFocus()
        } else if(!canNext && canPrevious && next.isFocused && !next.isInTouchMode) {
            previous.isEnabled=true
            previous.requestFocus()
        }
        previous.isEnabled=canPrevious
        next.isEnabled=canNext
        val column=cursor.current
        status.text=if(column==null) {
            if(next.isEnabled) "World blueprint preview. Select a sampled column."
            else "World blueprint preview. No columns sampled."
        } else {
            val belt=when(column.belt) { SurveyContour.CINDER->"Cinder"; SurveyContour.GLOAM->"Gloam"; else->"Verdant" }
            fun potential(value:Int)=if(value<0) "Not sampled" else "$value out of 100"
            "Column ${column.worldX} · Surface row ${column.surfaceY} · $belt\n"+
                "Glassblight, shallow crust potential: ${potential(column.glassblight)}\n"+
                "Hushwell, deep attenuation potential: ${potential(column.hushwell)}"
        }
        onSelection(cursor.selectedSlot)
    }
}
