// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat

/** Call on the main thread with an attached activity. No world, native
 * generator, clipboard, player choices or preferences are modified. */
internal object ForgeControlChecks {
    fun verify(activity:Activity)=withAttachedAccessibilityFixture(activity) { fixture ->
        if(android.os.Build.VERSION.SDK_INT>=30)checkSafeArea(activity)
        val values=IntArray(ForgeSpec.COUNT)
        val index=ForgeSpec.names.indexOf("Reservoir abundance")
        check(index>=0)
        val title=ForgeSpec.names[index]
        var changes=0
        var chosen=false
        val controls=object:ForgeControls(activity) {
            val field=slider(index,values) { changes++ }
            val entry=card("Style","Continental",selected=true) { chosen=true }
        }
        val box=controls.field
        box.layoutDirection=View.LAYOUT_DIRECTION_LTR
        fixture.mountAccessibilityFixture(box)
        val head=box.getChildAt(0) as ViewGroup
        val row=box.getChildAt(1) as ViewGroup
        val less=row.getChildAt(0) as Button
        val seek=row.getChildAt(1) as SeekBar
        val more=row.getChildAt(2) as Button
        val density=activity.resources.displayMetrics.density
        fun layout() {
            val width=(252*density+.5f).toInt()
            box.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
            box.layout(0,0,width,box.measuredHeight)
            val target=(48*density+.5f).toInt()
            for(view in listOf(less,seek,more))check(view.height>=target && view.width>=target)
            for(i in 0 until head.childCount) {
                val label=head.getChildAt(i) as TextView
                check(label.layout.height<=label.height && label.layout.getEllipsisCount(0)==0)
            }
        }
        fun state(expected:Int,spoken:String,n:Int) {
            check(values[index]==expected && changes==n && seek.progress==expected)
            check(less.isEnabled==(expected> -3) && more.isEnabled==(expected<3))
            val node=AccessibilityNodeInfoCompat.wrap(seek.createAccessibilityNodeInfo())
            check(node.contentDescription==title && node.stateDescription==spoken)
            val range=checkNotNull(node.rangeInfo)
            check(range.min== -3f && range.max==3f && range.current==expected.toFloat())
            check(node.actionList.any { it.id==AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
        }
        fun set(value:Int) {
            check(seek.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value.toFloat()) }))
        }
        layout()
        val y=row.top
        state(0,"Standard, zero",0)
        check(less.contentDescription=="Decrease $title" && more.contentDescription=="Increase $title")
        check(less.performClick())
        state(-1,"Minus 1",1)
        set(-3)
        state(-3,"Minus 3",2)
        check(seek.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT)))
        state(-2,"Minus 2",3)
        set(2)
        check(more.performClick())
        state(3,"Plus 3",5)
        layout()
        check(row.top==y)
        check(seek.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_LEFT)))
        state(2,"Plus 2",6)
        set(0)
        state(0,"Standard, zero",7)
        check(values.all { it==0 })
        fixture.mountAccessibilityFixture(controls.entry)
        val card=controls.entry.createAccessibilityNodeInfo()
        check(card.className==Button::class.java.name && card.isSelected && card.isClickable)
        check(controls.entry.performClick() && chosen)
        checkPinActions(activity,fixture)
    }

    private fun checkPinActions(activity:Activity,fixture:android.widget.FrameLayout) {
        val preview=ForgePreview(142L,4096,1024,320,List(160){ ForgeColumn(315,315,7,2,-1,it,0,0) })
        val sample=ForgeSurvey.from("Continental",preview)
        val vista=ForgeVista(activity)
        val first=VistaPoint(VistaLayer.DEPTHS,159)
        val second=VistaPoint(VistaLayer.CLIMATE,0)
        val draft=ForgeChoice(142L,null)
        var saved:String?=null
        var allow=true
        fun panel()=ForgeComparison(activity,saved,{ saved=it },
            { ForgePin.capture(checkNotNull(draft.share("")),vista.point,it) },
            {
                if(allow) {
                    check(draft.recall(it.code)=="142")
                    vista.show(preview,false,it.point)
                }
                allow
            }).also { fixture.mountAccessibilityFixture(it.view) }
        var controls=panel()
        fun button(label:String):Button {
            val nodes=ArrayList<View>()
            controls.view.findViewsWithText(nodes,label,View.FIND_VIEWS_WITH_TEXT)
            return nodes.filterIsInstance<Button>().single { it.text==label && it.isShown }
        }
        fun tap(label:String) {
            val node=button(label)
            check(node.isEnabled && node.performClick())
        }
        check(!button("Pin landscape to compare").isEnabled)
        vista.show(preview,false,first)
        controls.update(sample)
        tap("Pin landscape to compare")
        val original=checkNotNull(saved)
        val minTarget=48*activity.resources.displayMetrics.density
        for(width in listOf(252,480)) {
            val box=controls.view
            val w=(width*activity.resources.displayMetrics.density+.5f).toInt()
            box.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
            box.layout(0,0,w,box.measuredHeight)
            for(label in listOf("Recall","Swap","Clear")) {
                val node=button(label)
                check(node.width+.5f>=minTarget && node.height+.5f>=minTarget)
                check(node.lineCount==1 && node.layout.getEllipsisCount(0)==0)
            }
        }
        vista.show(preview,false,second)
        draft.difficulty=2
        controls=panel()
        check(!button("Swap").isEnabled)
        controls.update(sample)
        allow=false
        tap("Swap")
        check(saved==original && vista.point==second)
        allow=true
        tap("Swap")
        check(vista.point==first && draft.difficulty==1 && ForgePin.decode(saved)?.point==second)
        tap("Swap")
        check(vista.point==second && draft.difficulty==2 && saved==original)
        controls.update(null)
        check(!button("Swap").isEnabled)
        tap("Recall")
        check(vista.point==first && saved==original)
        check(button("Clear").contentDescription=="Clear comparison")
        tap("Clear")
        check(saved==null && vista.point==first)
    }

    @android.annotation.TargetApi(30)
    private fun checkSafeArea(activity:Activity) {
        val panel=android.widget.LinearLayout(activity).apply {
            orientation=android.widget.LinearLayout.VERTICAL
            addView(View(activity),android.widget.LinearLayout.LayoutParams(-1,0,1f))
            addView(Button(activity).apply { text="Create World" },-1,126)
        }
        fun checkLayout(w:Int,h:Int,left:Int,right:Int,nav:Int,ime:Int) {
            val bars=android.graphics.Insets.of(left,84,right,nav)
            val keyboard=android.graphics.Insets.of(0,0,0,ime)
            val insets=android.view.WindowInsets.Builder()
                .setInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars(),bars)
                .setInsets(android.view.WindowInsets.Type.ime(),keyboard).build()
            applyForgeSafeArea(panel,insets,29,10,13)
            panel.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
            panel.layout(0,0,w,h)
            val button=panel.getChildAt(1)
            check(button.left==left+29 && button.right==w-right-29)
            check(panel.paddingTop==94 && button.height==126)
            check(button.bottom==h-maxOf(nav,ime)-13)
        }
        checkLayout(1080,2400,0,0,126,0)
        checkLayout(1080,2400,0,0,126,842)
        checkLayout(1482,1536,0,0,56,0)
        checkLayout(2400,1080,112,126,0,0)
        checkLayout(1080,2400,0,0,126,0)
    }
}
