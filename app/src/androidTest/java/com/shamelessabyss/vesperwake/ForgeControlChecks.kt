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
    }
}
