package com.shamelessabyss.vesperwake

import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.shamelessabyss.vesperwake.core.ControlProfile

/** Window-attached native SeekBar action and node evidence; no preference writes or TalkBack session. */
internal fun verifyControlsSliderSpeech(context:Activity) = withAttachedAccessibilityFixture(context) { fixture ->
    val scaled=context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale=2f })
    val initial=ControlProfile()
    val editor=ControlsEditor(scaled,initial)
    fixture.mountAccessibilityFixture(editor.scroll)
    val group=editor.scroll.getChildAt(0) as LinearLayout
    fun slider(label:String):SeekBar=(0 until group.childCount).asSequence().map { group.getChildAt(it) }
        .filterIsInstance<SeekBar>().single { it.contentDescription==label }
    fun state(slider:SeekBar,expected:String) {
        val node=AccessibilityNodeInfoCompat.wrap(slider.createAccessibilityNodeInfo())
        check(node.stateDescription?.toString()==expected) {
            "${slider.contentDescription}: expected accessibility value '$expected', got '${node.stateDescription}'"
        }
        check(node.actionList.any { it.id==AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
        val range=checkNotNull(node.rangeInfo)
        check(range.min==slider.min.toFloat() && range.max==slider.max.toFloat() &&
            range.current==slider.progress.toFloat())
    }
    val size=slider("Stick size")
    state(size,"${initial.sizeDp} density-independent pixels")
    val start=slider("Fixed-stick top area")
    state(start,"${initial.activationStart} percent from the top, in fixed mode")
    val width=slider("Fixed-stick side area")
    state(width,"${initial.activationWidth} percent per side, in fixed mode")
    val original=editor.result()
    check(start.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
        Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,74f) }))
    state(start,"74 percent from the top, in fixed mode")
    val caption=group.getChildAt(group.indexOfChild(start)-1) as TextView
    check(caption.text=="Fixed-stick top area: 74% down" &&
        caption.importantForAccessibility==View.IMPORTANT_FOR_ACCESSIBILITY_NO)
    check(editor.result()==original.copy(activationStart=74))
}
