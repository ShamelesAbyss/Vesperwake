package com.shamelessabyss.vesperwake

import android.view.MotionEvent
import com.shamelessabyss.vesperwake.core.SurveyTapGate

/** Isolated specimen adapter; call only from a dedicated view's gesture arbitration. */
internal class SurveyConfirmedTap(
    slopPx:Float,
    private val select:(Float)->Boolean,
) {
    private val gate=SurveyTapGate(slopPx)
    fun cancel() = gate.cancel()
    /** Returns true only when an actual new sample is selected. Not a dispatch/consume flag. */
    fun observe(event:MotionEvent):Boolean {
        if(event.pointerCount!=1) { gate.cancel(); return false }
        val pointer=event.getPointerId(0)
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> gate.down(pointer,event.x,event.y)
            MotionEvent.ACTION_MOVE -> {
                // Coalesced movement can contain the far excursion even if latest x/y returned.
                for(i in 0 until event.historySize) {
                    gate.move(pointer,event.getHistoricalX(0,i),event.getHistoricalY(0,i))
                }
                gate.move(pointer,event.x,event.y)
            }
            MotionEvent.ACTION_UP -> return gate.up(pointer,event.x,event.y)?.let(select) ?: false
            else -> gate.cancel()
        }
        return false
    }
}
