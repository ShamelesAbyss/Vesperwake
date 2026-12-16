package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.shamelessabyss.vesperwake.core.ControlProfile

/** Detached native SeekBar action and node evidence only; no preferences or TalkBack session. */
internal fun verifyControlsSliderSpeech(context:Context) {
    val scaled=context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale=2f })
    val editor=ControlsEditor(scaled,ControlProfile())
    val group=editor.scroll.getChildAt(0) as LinearLayout
    fun slider(label:String):SeekBar=(0 until group.childCount).asSequence().map { group.getChildAt(it) }
        .filterIsInstance<SeekBar>().single { it.contentDescription==label }
    fun state(slider:SeekBar,expected:String) {
        val node=AccessibilityNodeInfoCompat.wrap(slider.createAccessibilityNodeInfo())
        check(node.stateDescription?.toString()==expected)
        check(node.actionList.any { it.id==AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
        val range=checkNotNull(node.rangeInfo)
        check(range.min==slider.min.toFloat() && range.max==slider.max.toFloat() &&
            range.current==slider.progress.toFloat())
    }
    val size=slider("Stick size")
    state(size,"53 density-independent pixels")
    val start=slider("Thumb zone starts")
    state(start,"61 percent from the top")
    val width=slider("Thumb zone width")
    state(width,"42 percent per side")
    val original=editor.result()
    check(start.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
        Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,74f) }))
    state(start,"74 percent from the top")
    val caption=group.getChildAt(group.indexOfChild(start)-1) as TextView
    check(caption.text=="Thumb zone starts: 74% down" &&
        caption.importantForAccessibility==View.IMPORTANT_FOR_ACCESSIBILITY_NO)
    check(editor.result()==original.copy(activationStart=74))
}
