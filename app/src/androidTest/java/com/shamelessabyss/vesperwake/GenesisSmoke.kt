package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.shamelessabyss.vesperwake.core.Sandbox
import java.io.File
import java.util.ArrayDeque

/** Test APK only: real touches at focused View bounds, visible dialog semantics, and on-disk save. */
class GenesisSmoke : Instrumentation() {
    override fun onCreate(arguments:Bundle?) { super.onCreate(arguments); start() }
    private fun checkpoint(text:String) {
        sendStatus(1, Bundle().apply { putString("stage",text) })
    }
    @Volatile private var resumed:Activity?=null
    private val observer=object:Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(a:Activity,b:Bundle?) {}
        override fun onActivityStarted(a:Activity) {}
        override fun onActivityResumed(a:Activity) { if(a is MainActivity) resumed=a }
        override fun onActivityPaused(a:Activity) { if(resumed===a) resumed=null }
        override fun onActivityStopped(a:Activity) {}
        override fun onActivitySaveInstanceState(a:Activity,b:Bundle) {}
        override fun onActivityDestroyed(a:Activity) { if(resumed===a) resumed=null }
    }
    private fun launch() {
        resumed=null
        val i=Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        runOnMainSync { targetContext.startActivity(i) }
        repeat(60) {
            if(resumed!=null) return
            SystemClock.sleep(250)
        }
        error("No activity resume callback")
    }
    private fun find(text:String):AccessibilityNodeInfo? {
        val root=uiAutomation.rootInActiveWindow ?: return null
        if (root.packageName?.toString() != targetContext.packageName) return null
        val queue=ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var steps=0
        while(queue.isNotEmpty() && steps++<512) {
            val n=queue.removeFirst()
            if(n.isVisibleToUser && n.text?.toString()?.contains(text)==true) return n
            for(i in 0 until n.childCount.coerceAtMost(64)) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }
    private fun target(text:String):AccessibilityNodeInfo {
        repeat(60) {
            find(text)?.let { return it }
            SystemClock.sleep(200)
        }
        error("No visible control: $text")
    }
    private fun button(label: String): PointF {
        repeat(50) {
            var point: PointF? = null
            runOnMainSync {
                val adornments = resumed?.window?.decorView
                if (adornments != null && adornments.hasWindowFocus()) {
                    val queue = ArrayDeque<View>()
                    queue.add(adornments)
                    var steps = 0
                    while (queue.isNotEmpty() && steps++ < 512) {
                        val v = queue.removeFirst()
                        if (v is Button && v.text.toString() == label && v.isShown && v.isEnabled) {
                            val visible = Rect()
                            if (v.getLocalVisibleRect(visible) && !visible.isEmpty) {
                                val origin = IntArray(2)
                                v.getLocationOnScreen(origin)
                                point = PointF(origin[0]+visible.exactCenterX(), origin[1]+visible.exactCenterY())
                                break
                            }
                        }
                        if (v is ViewGroup) for (n in 0 until v.childCount) queue.add(v.getChildAt(n))
                    }
                }
            }
            point?.let { return it }
            SystemClock.sleep(150)
        }
        error("No visible focused button: $label")
    }
    private fun touch(label: String, holdMs: Long = 0) {
        val spot = button(label)
        val now = SystemClock.uptimeMillis()
        fun send(action: Int): Boolean {
            val event = MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,spot.x,spot.y,0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            return try { uiAutomation.injectInputEvent(event,true) } finally { event.recycle() }
        }
        check(send(MotionEvent.ACTION_DOWN)) { "Touch down failed: $label" }
        if (holdMs > 0) SystemClock.sleep(holdMs)
        check(send(MotionEvent.ACTION_UP)) { "Touch up failed: $label" }
    }
    private fun dismissDialog(marker: String, restored: String) {
        target(marker)
        val now = SystemClock.uptimeMillis()
        fun back(action: Int) = KeyEvent(now, SystemClock.uptimeMillis(), action,
            KeyEvent.KEYCODE_BACK, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
        val down = uiAutomation.injectInputEvent(back(KeyEvent.ACTION_DOWN), true)
        val up = uiAutomation.injectInputEvent(back(KeyEvent.ACTION_UP), true)
        check(down && up) { "Could not inject Back while dialog was visible: $marker" }
        button(restored)
    }
    override fun onStart() {
        val result=Bundle()
        val owner=targetContext.applicationContext as Application
        owner.registerActivityLifecycleCallbacks(observer)
        try {
            checkpoint("launch-request")
            launch()
            checkpoint("activity-resumed")
            button("Left"); button("Build")
            checkpoint("controls-visible")
            touch("Right",560)
            checkpoint("movement-injected")
            touch("Craft")
            target("Press stone"); target("Kindle lumen"); target("Mossbound Pick")
            checkpoint("craft-visible")
            dismissDialog("Mossbound Pick", "Craft")
            checkpoint("craft-dismissed")
            touch("Survey")
            target("A Light to Come Back To"); target("nearby earth")
            dismissDialog("A Light to Come Back To", "Guard")
            checkpoint("survey-visible-and-dismissed")
            touch("Info")
            target("Field diagnostics"); target("Android Canvas")
            dismissDialog("Field diagnostics", "Sound")
            checkpoint("diagnostics-visible-and-dismissed")
            val preferences=targetContext.getSharedPreferences("vesper_audio",Context.MODE_PRIVATE)
            val initial=preferences.getBoolean("cues_enabled",false)
            fun confirmSound(expected:Boolean) {
                repeat(25) {
                    if(preferences.getBoolean("cues_enabled",false)==expected) return
                    SystemClock.sleep(80)
                }
                error("Sound toggle preference did not become $expected")
            }
            touch("Sound"); confirmSound(!initial)
            touch("Sound"); confirmSound(initial)
            checkpoint("sound-toggle-verified")
            SystemClock.sleep(1300)
            val image=uiAutomation.takeScreenshot() ?: error("No emulator screenshot")
            File(targetContext.filesDir,"genesis-smoke.png").outputStream().use { out ->
                check(image.compress(Bitmap.CompressFormat.PNG,100,out))
            }
            image.recycle()
            runOnMainSync { checkNotNull(resumed) { "No active gameplay Activity to pause" }.moveTaskToBack(true) }
            val save=File(targetContext.filesDir,"vesperwake-world-v1.bin")
            var saved=false
            for(i in 0..30) {
                if(save.isFile && save.length()>73) { saved=true; break }
                SystemClock.sleep(200)
            }
            check(saved) { "Activity pause did not write a world save" }
            checkpoint("save-written")
            val world=Sandbox.decode(save.readBytes())
            val start=Sandbox.begin(world.seed).x
            check(world.x-start > .65) { "Touch did not move the player right: ${world.x} vs $start" }
            checkpoint("movement-verified-from-save")
            launch()
            button("Left"); button("Info")
            checkpoint("reopen-verified")
            checkpoint("about-to-finish")
            result.putString("stream","\nGENESIS_SMOKE_PASS: actual world movement, crafting and survey dialogs, diagnostics, sound preference, screenshot, local save and Activity reopen\n")
            finish(Activity.RESULT_OK,result)
        } catch(t:Throwable) {
            result.putString("stream","\nGENESIS_SMOKE_FAIL: ${t.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED,result)
        } finally { owner.unregisterActivityLifecycleCallbacks(observer) }
    }
}
