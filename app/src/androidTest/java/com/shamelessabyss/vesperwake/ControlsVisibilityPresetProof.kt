package com.shamelessabyss.vesperwake

import android.app.Activity
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.shamelessabyss.vesperwake.core.ControlProfile

/** Real window-attached editor fixture; no persistence, TalkBack or live dialog workflow. */
internal fun verifyControlsVisibilityPreset(context:Activity) = withAttachedAccessibilityFixture(context) { fixture ->
    val configured=context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale=2f })
    val scaled=object:ContextWrapper(configured) {
        override fun getSharedPreferences(name:String?, mode:Int):SharedPreferences {
            check(name!="vesper_controls_v1") { "Preset editor accessed persistent controls" }
            return super.getSharedPreferences(name,mode)
        }
    }
    val start=ControlProfile()
    val editor=ControlsEditor(scaled,start)
    fixture.mountAccessibilityFixture(editor.scroll)
    val group=editor.scroll.getChildAt(0) as LinearLayout
    val children=(0 until group.childCount).map(group::getChildAt)
    val preset=children.filter { it.javaClass==Button::class.java }.map { it as Button }
        .single { it.text.toString()=="Load visibility preset" }
    val description=group.getChildAt(group.indexOfChild(preset)+1) as TextView
    check(description.text.toString()=="Larger, more opaque sticks where they fit, and less moving weather. Tap Apply to keep these settings.")
    val width=(230*scaled.resources.displayMetrics.density).toInt()
    description.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
    description.layout(0,0,width,description.measuredHeight)
    check(description.lineCount>=2)
    check(description.layout.getEllipsisCount(description.lineCount-1)==0)
    fun slider(label:String)=children.filterIsInstance<SeekBar>().single { it.contentDescription==label }
    fun flag(label:String)=children.filterIsInstance<CheckBox>().single { it.text.toString()==label }
    val autoMine=flag("Auto-mine with aim stick (off: aim only; hold Use to mine)")
    val size=slider("Stick size")
    val opacity=slider("Stick opacity")
    val weather=flag("Reduce weather motion")
    check(group.indexOfChild(preset)<group.indexOfChild(size))
    fun assertVisible(seek:SeekBar,value:Int,caption:String,spoken:String) {
        check(seek.progress==value)
        check((group.getChildAt(group.indexOfChild(seek)-1) as TextView).text.toString()==caption)
        val node=AccessibilityNodeInfoCompat.wrap(seek.createAccessibilityNodeInfo())
        check(node.stateDescription?.toString()==spoken)
        check(node.rangeInfo?.current==value.toFloat())
    }
    fun move(seek:SeekBar,value:Int) {
        check(seek.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
            Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value.toFloat()) }))
    }
    check(editor.result()==start && !weather.isChecked)
    check(start.autoMine && autoMine.isChecked)
    assertVisible(size,start.sizeDp,"Stick size: ${start.sizeDp} dp","${start.sizeDp} density-independent pixels")
    assertVisible(opacity,start.opacity,"Stick opacity: ${start.opacity}%","${start.opacity} percent")
    move(size,44)
    move(opacity,58)
    move(slider("Dead zone"),26)
    move(slider("Movement sensitivity"),132)
    flag("Left-handed layout").performClick()
    flag("Tactile feedback").performClick()
    autoMine.performClick()
    val draft=start.copy(sizeDp=44,opacity=58,deadZonePercent=26,sensitivity=132,mirrored=true,haptics=false,autoMine=false)
    check(editor.result()==draft)
    val expected=draft.copy(sizeDp=68,opacity=92,reduceWeatherMotion=true)
    // A separate draft reopened from the original (the dialog's discard path) starts unchanged.
    check(ControlsEditor(scaled,start).result()==start)
    val focused=preset.requestFocus()
    check(preset.performClick() && editor.result()==expected && weather.isChecked)
    if(focused) check(preset.isFocused)
    check(group.getChildAt(group.indexOfChild(size))===size)
    assertVisible(size,expected.sizeDp,"Stick size: ${expected.sizeDp} dp","${expected.sizeDp} density-independent pixels")
    assertVisible(opacity,expected.opacity,"Stick opacity: ${expected.opacity}%","${expected.opacity} percent")
    check(flag("Left-handed layout").isChecked && !flag("Tactile feedback").isChecked &&
        !autoMine.isChecked)
    check(preset.performClick() && editor.result()==expected && weather.isChecked)
    check(ControlsEditor(scaled,start).result()==start)
    move(size,76)
    move(opacity,100)
    weather.performClick()
    check(!weather.isChecked)
    check(preset.performClick() && editor.result()==expected.copy(sizeDp=76,opacity=100))
    assertVisible(size,76,"Stick size: 76 dp","76 density-independent pixels")
    assertVisible(opacity,100,"Stick opacity: 100%","100 percent")
    verifyControlPresets(context)
}


/** Real SharedPreferences API, but scoped to a test-only name, never live control settings. */
internal fun verifyPersistedAutoMineChoice(context:Activity) {
    val testName="prisma_fixture_auto_mine"
    val isolated=object:ContextWrapper(context) {
        override fun getSharedPreferences(name:String?,mode:Int):SharedPreferences {
            check(name=="vesper_controls_v1")
            return super.getSharedPreferences(testName,mode)
        }
    }
    val storage=context.getSharedPreferences(testName,android.content.Context.MODE_PRIVATE)
    check(storage.edit().clear().commit())
    try {
        val first=ControlStore(isolated).read()
        check(first.autoMine && !storage.contains("auto_mine"))
        check(first == com.shamelessabyss.vesperwake.core.ControlProfile().normalized())
        check(first.fixed && first.dragAnywhere && first.sizeDp==66 && first.opacity==72 && first.deadZonePercent==15)
        check(storage.edit().putInt("size",53).putInt("opacity",75).commit())
        check(ControlStore(isolated).read()==first.copy(sizeDp=53,opacity=75))
        val customized=first.copy(aimSensitivity=127,wideStart=70,wideWidth=36,mirrored=true,
            dragAnywhere=false,smoothMovement=false)
        ControlStore(isolated).write(customized)
        check(ControlStore(isolated).read()==customized)
        check(storage.edit().clear().putBoolean("fixed",false).putInt("dead_zone",18).commit())
        val legacy=ControlStore(isolated).read()
        check(!legacy.fixed && legacy.deadZonePercent==18)
        check(storage.edit().putBoolean("fixed",true).commit())
        check(!ControlStore(isolated).read().dragAnywhere)
        ControlStore(isolated).write(first.copy(autoMine=false))
        check(storage.contains("auto_mine") && !ControlStore(isolated).read().autoMine)
        ControlStore(isolated).write(first.copy(autoMine=true))
        check(storage.contains("auto_mine") && ControlStore(isolated).read().autoMine)
    } finally { check(storage.edit().clear().commit()) }
}
