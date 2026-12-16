package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.view.accessibility.AccessibilityNodeInfo
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import java.io.File
import java.util.ArrayDeque

/** Runs only in the Android test APK. Uses real accessibility actions rather than screen pixel guesses. */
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
    private fun tap(label:String) {
        val n=target(label)
        check(n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Accessibility activation failed: $label" }
    }
    private fun dismissDialog(marker: String, restored: String) {
        target(marker)
        val now = SystemClock.uptimeMillis()
        fun back(action: Int) = KeyEvent(now, SystemClock.uptimeMillis(), action,
            KeyEvent.KEYCODE_BACK, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
        val down = uiAutomation.injectInputEvent(back(KeyEvent.ACTION_DOWN), true)
        val up = uiAutomation.injectInputEvent(back(KeyEvent.ACTION_UP), true)
        check(down && up) { "Could not inject Back while dialog was visible: $marker" }
        target(restored)
    }
    override fun onStart() {
        val result=Bundle()
        try {
            checkpoint("launch-request")
            val activity=launch()
            checkpoint("activity-resumed")
            target("Left")
            checkpoint("controls-visible")
            repeat(7) { tap("Right"); SystemClock.sleep(60) }
            target("Build")
            tap("Craft")
            target("Press stone"); target("Kindle lumen"); target("Mossbound Pick")
            checkpoint("craft-visible")
            dismissDialog("Mossbound Pick", "Craft")
            checkpoint("craft-dismissed")
            tap("Survey")
            target("A Light to Come Back To"); target("nearby earth")
            dismissDialog("A Light to Come Back To", "Guard")
            checkpoint("survey-visible-and-dismissed")
            tap("Info")
            target("Field diagnostics"); target("Android Canvas")
            dismissDialog("Field diagnostics", "Sound")
            checkpoint("diagnostics-visible-and-dismissed")
            SystemClock.sleep(350)
            tap("Sound") // leave test preferences in their original off state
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
            launch()
            target("Left"); target("Info")
            checkpoint("reopen-verified")
            checkpoint("about-to-finish")
            result.putString("stream","\nGENESIS_SMOKE_PASS: controls, crafting dialog, diagnostics, sound toggle, screenshot, local save and Activity reopen\n")
            finish(Activity.RESULT_OK,result)
        } catch(t:Throwable) {
            result.putString("stream","\nGENESIS_SMOKE_FAIL: ${t.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED,result)
        }
    }
}
