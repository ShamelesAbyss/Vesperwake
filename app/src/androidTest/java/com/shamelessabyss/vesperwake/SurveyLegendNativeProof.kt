package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.SurveyColumnCursor
import com.shamelessabyss.vesperwake.core.SurveyObservedColumn

/** Independent test-only scenario. No MainActivity, mutation, window, fixture or save. */
internal fun Instrumentation.qualifySurveyLegendNative() {
    runOnMainSync {
        val ctx=ContextThemeWrapper(targetContext,android.R.style.Theme_Material)
        val root=LinearLayout(ctx).apply { orientation=LinearLayout.VERTICAL }
        val status=TextView(ctx)
        // Detached focus fixture models the non-touch keyboard branch only.
        fun keyboardButton()=object:Button(ctx) {
            override fun isInTouchMode()=false
        }.apply { isFocusableInTouchMode=true }
        val previous=keyboardButton()
        val next=keyboardButton()
        root.addView(status); root.addView(previous); root.addView(next)
        val records=List(48) { i ->
            when(i) {
                3->SurveyObservedColumn(-10,18,0,-1,0)
                10->SurveyObservedColumn(512,7,2,55,-1)
                else->null
            }
        }
        val selections=ArrayList<Int?>()
        val binding=SurveyLegendBinding(SurveyColumnCursor(records),status,previous,next){selections.add(it)}
        check(status.accessibilityLiveRegion==View.ACCESSIBILITY_LIVE_REGION_POLITE)
        check(status.text.contains("Select a sampled column") && previous.isEnabled && next.isEnabled)
        check(next.performClick() && selections.last()==3)
        check(status.text.contains("Column -10") && status.text.contains("Not sampled") && status.text.contains("0 out of 100"))
        check(!previous.isEnabled && next.isEnabled)
        // Real native Button clicks and hierarchy focus, no Activity or hardware required by this fixture.
        root.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.AT_MOST))
        root.layout(0,0,root.measuredWidth,root.measuredHeight)
        check(next.requestFocus() && next.isFocused)
        check(next.performClick() && previous.isFocused && !next.isEnabled)
        check(previous.performClick() && next.isFocused && !previous.isEnabled)
        check(binding.onKey(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT)))
        check(status.text.contains("Column 512") && status.text.contains("55 out of 100") && !status.text.contains("Column -10"))
        check(previous.isEnabled && !next.isEnabled)
        val noChange=selections.size
        val tap=SurveyConfirmedTap(12f) { x->binding.selectAt(x,360,180) }
        fun motion(action:Int,x:Float,y:Float,time:Long):Boolean {
            val e=MotionEvent.obtain(1000L,time,action,x,y,0)
            return try { tap.observe(e) } finally { e.recycle() }
        }
        // x≈35 is exact slot 3 (144+ px canvas, 48 columns), x≈56 is a gap.
        motion(MotionEvent.ACTION_DOWN,35f,40f,1000L)
        motion(MotionEvent.ACTION_MOVE,90f,40f,1010L)
        check(!motion(MotionEvent.ACTION_UP,35f,40f,1020L) && selections.size==noChange)
        motion(MotionEvent.ACTION_DOWN,56f,40f,1030L)
        check(!motion(MotionEvent.ACTION_UP,56f,40f,1040L) && selections.size==noChange)
        motion(MotionEvent.ACTION_DOWN,35f,40f,1050L)
        motion(MotionEvent.ACTION_CANCEL,35f,40f,1060L)
        check(!motion(MotionEvent.ACTION_UP,35f,40f,1070L) && selections.size==noChange)
        motion(MotionEvent.ACTION_DOWN,35f,40f,1080L)
        check(motion(MotionEvent.ACTION_UP,35f,40f,1090L) && selections.last()==3)
        check(status.text.contains("Column -10") && !status.text.contains("Column 512"))
        check(!binding.onKey(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_RIGHT)))

        root.measure(View.MeasureSpec.makeMeasureSpec(540,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(900,View.MeasureSpec.AT_MOST))
        root.layout(0,0,root.measuredWidth,root.measuredHeight)
        val image=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        try {
            root.draw(Canvas(image))
            val layout=checkNotNull(status.layout)
            check(layout.getLineEnd(layout.lineCount-1)==status.text.length)
            check((0 until layout.lineCount).none { layout.getEllipsisCount(it)>0 })
            check(layout.height<=status.height-status.compoundPaddingTop-status.compoundPaddingBottom+1)
        } finally { image.recycle() }
    }
}
