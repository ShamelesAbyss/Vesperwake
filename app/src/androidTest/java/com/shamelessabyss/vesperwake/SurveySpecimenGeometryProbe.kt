package com.shamelessabyss.vesperwake

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.SurveyColumnLayout
import com.shamelessabyss.vesperwake.core.SurveyTableExhibit

/** Instrumentation only: invoke on the main thread; never touches game or saves. */
internal fun checkSurveySpecimenGeometryForSmoke(context:Context) {
    val exhibit=SurveyTableExhibit.read()
    val cursor=exhibit.cursor()
    val status=TextView(context)
    val previous=Button(context)
    val next=Button(context)
    val view=SurveyExhibitView(context,exhibit.contour)
    view.bind(SurveyLegendBinding(cursor,status,previous,next,view::select))
    fun resize(w:Int,h:Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
        view.layout(0,0,view.measuredWidth,view.measuredHeight)
    }
    fun send(action:Int,down:Long,x:Float) {
        val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,55f,0).apply {
            source=InputDevice.SOURCE_TOUCHSCREEN
        }
        try { check(view.onTouchEvent(e)) } finally { e.recycle() }
    }
    resize(360,150); check(view.isFocusable)
    val old=SystemClock.uptimeMillis()
    send(MotionEvent.ACTION_DOWN,old,150f)
    resize(480,150); check(view.isFocusable)
    send(MotionEvent.ACTION_UP,old,150f)
    check(cursor.selectedSlot==null) { "Pre-resize touch acquired a sample in the new geometry" }
    val fresh=SystemClock.uptimeMillis()
    send(MotionEvent.ACTION_DOWN,fresh,150f); send(MotionEvent.ACTION_UP,fresh,150f)
    val selected=checkNotNull(cursor.selectedSlot)
    check(selected==SurveyColumnLayout.slotAt(150f,480,150,exhibit.contour.columns))
    resize(72,150)
    check(view.height==0 && !view.isFocusable) { "Collapsed graph is a hidden keyboard stop" }
    check(cursor.selectedSlot==selected)
    check(next.isEnabled && next.performClick() && cursor.selectedSlot!=selected)
}
