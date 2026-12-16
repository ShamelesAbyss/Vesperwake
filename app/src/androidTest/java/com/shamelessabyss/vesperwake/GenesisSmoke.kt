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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
    private fun launch():Activity {
        val app=targetContext.applicationContext as Application
        val ready=CountDownLatch(1)
        var result:Activity?=null
        val observer=object:Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a:Activity,b:Bundle?) {}
            override fun onActivityStarted(a:Activity) {}
            override fun onActivityResumed(a:Activity) {
                if(a is MainActivity) { result=a; ready.countDown() }
            }
            override fun onActivityPaused(a:Activity) {}
            override fun onActivityStopped(a:Activity) {}
            override fun onActivitySaveInstanceState(a:Activity,b:Bundle) {}
            override fun onActivityDestroyed(a:Activity) {}
        }
        app.registerActivityLifecycleCallbacks(observer)
        try {
            val i=Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            runOnMainSync { targetContext.startActivity(i) }
            check(ready.await(15,TimeUnit.SECONDS)) { "No activity resume callback" }
            return requireNotNull(result)
        } finally { app.unregisterActivityLifecycleCallbacks(observer) }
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
    private fun button(activity: Activity, label: String): PointF {
        repeat(50) {
            var point: PointF? = null
            runOnMainSync {
                val adornments = activity.window.decorView
                if (adornments.hasWindowFocus()) {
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
    private fun touch(activity: Activity, label: String, holdMs: Long = 0) {
        val spot = button(activity,label)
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
    private fun dismissDialog(activity: Activity, marker: String, restored: String) {
        target(marker)
        val now = SystemClock.uptimeMillis()
        fun back(action: Int) = KeyEvent(now, SystemClock.uptimeMillis(), action,
            KeyEvent.KEYCODE_BACK, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
        val down = uiAutomation.injectInputEvent(back(KeyEvent.ACTION_DOWN), true)
        val up = uiAutomation.injectInputEvent(back(KeyEvent.ACTION_UP), true)
        check(down && up) { "Could not inject Back while dialog was visible: $marker" }
        button(activity,restored)
    }
    override fun onStart() {
        val result=Bundle()
        try {
            checkpoint("launch-request")
            val activity=launch()
            checkpoint("activity-resumed")
            button(activity,"Left"); button(activity,"Build")
            checkpoint("controls-visible")
            touch(activity,"Right",560)
            checkpoint("movement-injected")
            touch(activity,"Craft")
            target("Press stone"); target("Kindle lumen"); target("Mossbound Pick")
            checkpoint("craft-visible")
            dismissDialog(activity,"Mossbound Pick", "Craft")
            checkpoint("craft-dismissed")
            touch(activity,"Survey")
            target("A Light to Come Back To"); target("nearby earth")
            dismissDialog(activity,"A Light to Come Back To", "Guard")
            checkpoint("survey-visible-and-dismissed")
            touch(activity,"Info")
            target("Field diagnostics"); target("Android Canvas")
            dismissDialog(activity,"Field diagnostics", "Sound")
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
            touch(activity,"Sound"); confirmSound(!initial)
            touch(activity,"Sound"); confirmSound(initial)
            checkpoint("sound-toggle-verified")
            SystemClock.sleep(1300)
            val image=uiAutomation.takeScreenshot() ?: error("No emulator screenshot")
            File(targetContext.filesDir,"genesis-smoke.png").outputStream().use { out ->
                check(image.compress(Bitmap.CompressFormat.PNG,100,out))
            }
            image.recycle()
            runOnMainSync { activity.moveTaskToBack(true) }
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
            val reopened=launch()
            button(reopened,"Left"); button(reopened,"Info")
            checkpoint("reopen-verified")
            checkpoint("about-to-finish")
            result.putString("stream","\nGENESIS_SMOKE_PASS: actual world movement, crafting and survey dialogs, diagnostics, sound preference, screenshot, local save and Activity reopen\n")
            finish(Activity.RESULT_OK,result)
        } catch(t:Throwable) {
            result.putString("stream","\nGENESIS_SMOKE_FAIL: ${t.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED,result)
        }
    }
}
