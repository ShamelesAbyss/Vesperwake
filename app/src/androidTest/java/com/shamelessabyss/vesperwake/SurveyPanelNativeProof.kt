package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.content.Context
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.SurveyColumnLayout
import com.shamelessabyss.vesperwake.core.SurveyTableExhibit
import kotlin.math.*

/** Native offscreen Android panel scenario; no Activity, gameplay or save filesystem. */
internal fun Instrumentation.qualifySurveyPanelNative() {
    runOnMainSync {
        val ctx=ContextThemeWrapper(targetContext,android.R.style.Theme_Material)
        for(width in intArrayOf(144,540,940)) {
            val panel=surveyTablePanel(ctx)
            panel.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1200,View.MeasureSpec.AT_MOST))
            panel.layout(0,0,panel.measuredWidth,panel.measuredHeight)
            val views=ArrayList<View>()
            fun scan(view:View) {
                views.add(view)
                if(view is ViewGroup) for(i in 0 until view.childCount) scan(view.getChildAt(i))
            }
            scan(panel)
            val title=views.filterIsInstance<TextView>().single { it.text==SurveyTableExhibit.TITLE }
            check(ViewCompat.isAccessibilityHeading(title))
            check(views.filterIsInstance<TextView>().any { it.text==SurveyTableExhibit.NOTICE })
            val next=views.filterIsInstance<Button>().single { it.text=="Next sample" }
            val prev=views.filterIsInstance<Button>().single { it.text=="Previous sample" }
            val status=views.filterIsInstance<TextView>().single {
                it.accessibilityLiveRegion==View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            val contour=views.filterIsInstance<SurveyExhibitView>().single()
            val show=SurveyColumnLayout.drawable(contour.width,contour.height,48)
            check(show==(width!=144)) { "Unexpected plot geometry at $width: ${contour.width}x${contour.height}" }
            fun hasMarker(slot:Int):Boolean {
                val w=contour.width; val h=contour.height
                val i=SurveyColumnLayout.inset(w,h)
                val cx=(i+(w-2f*i)*(slot+.5f)/48f).roundToInt()
                val cy=(h*.61f).roundToInt()
                val image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                try {
                    contour.draw(Canvas(image))
                    return (cx-1..cx+1).any { x ->
                        val pixel=image.getPixel(x,cy)
                        abs((pixel ushr 16 and 255)-255)<=12 &&
                            abs((pixel ushr 8 and 255)-218)<=12 &&
                            abs((pixel and 255)-162)<=12
                    }
                } finally { image.recycle() }
            }
            if(show) check(!hasMarker(0))
            check(next.performClick() && status.text.contains("Column -256"))
            check(!prev.isEnabled && next.isEnabled)
            if(show) check(hasMarker(0))
            check(next.performClick() && !status.text.contains("Column -256"))
            if(show) check(!hasMarker(0) && hasMarker(1))
            check(prev.performClick() && status.text.contains("Column -256"))
            if(!show) {
                val down=MotionEvent.obtain(1000,1000,MotionEvent.ACTION_DOWN,20f,12f,0)
                val up=MotionEvent.obtain(1000,1010,MotionEvent.ACTION_UP,20f,12f,0)
                try { check(!contour.onTouchEvent(down) && !contour.onTouchEvent(up)) }
                finally { down.recycle(); up.recycle() }
                check(status.text.contains("Column -256"))
            }
        }
        verifySurveyParentScroll(ctx)
    }
}

/** A real detached ScrollView owns intercepted gestures; direct child taps alone cannot prove it. */
private fun verifySurveyParentScroll(context:Context) {
    val panel=surveyTablePanel(context)
    val density=context.resources.displayMetrics.density
    val width=(400*density).roundToInt()
    val height=(205*density).roundToInt()
    panel.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
    panel.layout(0,0,panel.measuredWidth,panel.measuredHeight)
    val body=panel.getChildAt(0) as ViewGroup
    val children=(0 until body.childCount).map(body::getChildAt)
    val contour=children.filterIsInstance<SurveyExhibitView>().single()
    val status=children.filterIsInstance<TextView>().single {
        it.accessibilityLiveRegion==View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    check(contour.isFocusable && contour.height>0)
    val initialText=status.text.toString()
    fun locatePlot() {
        panel.scrollTo(0,(body.top+contour.top-(20*density).roundToInt()).coerceAtLeast(0))
    }
    locatePlot()
    val before=panel.scrollY
    check(before>0)
    var downs=0
    var cancellations=0
    contour.setOnTouchListener { _,event ->
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> downs++
            MotionEvent.ACTION_CANCEL -> cancellations++
        }
        false // Observe real routing, never consume it.
    }
    val inset=SurveyColumnLayout.inset(contour.width,contour.height)
    val x=body.left+contour.left+inset+(contour.width-2*inset)*.5f/48f
    fun plotY()=body.top+contour.top-panel.scrollY+contour.height*.63f
    fun send(down:Long,elapsed:Long,action:Int,y:Float) {
        val e=MotionEvent.obtain(down,down+elapsed,action,x,y,0).apply {
            source=InputDevice.SOURCE_TOUCHSCREEN
        }
        try { check(panel.dispatchTouchEvent(e)) } finally { e.recycle() }
    }
    val y=plotY()
    val middle=y-45*density
    val end=y-80*density
    check(y in 0f..height.toFloat() && end>=0)
    val base=(SystemClock.uptimeMillis()-1_000L).coerceAtLeast(0)
    send(base,0,MotionEvent.ACTION_DOWN,y)
    send(base,30,MotionEvent.ACTION_MOVE,middle)
    send(base,50,MotionEvent.ACTION_MOVE,end)
    // Stay still before lifting so the positive control cannot be captured by a fling.
    send(base,700,MotionEvent.ACTION_MOVE,end)
    send(base,1_000,MotionEvent.ACTION_UP,end)
    check(downs==1 && cancellations==1 && panel.scrollY>before) {
        "Expected ScrollView ownership: downs=$downs cancels=$cancellations scrollY=${panel.scrollY} before=$before"
    }
    check(status.text.toString()==initialText) { "A scroll changed the sampled column" }
    locatePlot()
    val fresh=SystemClock.uptimeMillis()
    send(fresh,0,MotionEvent.ACTION_DOWN,plotY())
    send(fresh,0,MotionEvent.ACTION_UP,plotY())
    check(downs==2 && cancellations==1 && status.text.contains("Column -256"))
}
