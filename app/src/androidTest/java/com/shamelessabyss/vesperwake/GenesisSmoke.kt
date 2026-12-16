package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.util.ArrayDeque

/** Runs only in the Android test APK. Uses real accessibility actions rather than screen pixel guesses. */
class GenesisSmoke : Instrumentation() {
    override fun onCreate(arguments:Bundle?) { super.onCreate(arguments); start() }
    private fun find(text:String):AccessibilityNodeInfo? {
        val root=uiAutomation.rootInActiveWindow ?: return null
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
    override fun onStart() {
        val result=Bundle()
        try {
            val intent=Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val activity=startActivitySync(intent)
            target("Left")
            repeat(7) { tap("Right"); SystemClock.sleep(60) }
            target("Build")
            tap("Craft")
            target("Press stone"); target("Kindle lumen"); target("Mossbound Pick")
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            target("Craft")
            tap("Survey")
            target("A Light to Come Back To"); target("nearby earth")
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            target("Guard")
            tap("Info")
            target("Field diagnostics"); target("Android Canvas")
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            tap("Sound")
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
            startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            target("Left"); target("Info")
            result.putString("stream","\nGENESIS_SMOKE_PASS: controls, crafting dialog, diagnostics, sound toggle, screenshot, local save and Activity reopen\n")
            finish(Activity.RESULT_OK,result)
        } catch(t:Throwable) {
            result.putString("stream","\nGENESIS_SMOKE_FAIL: ${t.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED,result)
        }
    }
}
