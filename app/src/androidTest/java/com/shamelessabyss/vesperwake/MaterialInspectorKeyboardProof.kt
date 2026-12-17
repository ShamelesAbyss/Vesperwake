package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.app.Instrumentation
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.MaterialInspection
import com.shamelessabyss.vesperwake.core.Tile
import java.io.File

/** Actual attached native window test; does not change system font or any save data. */
@Suppress("DEPRECATION")
internal fun Instrumentation.qualifyMaterialInspectorKeyboard(activity:Activity) {
    val stock=BackpackCatalog.fromStock(earth=0,moss=0,stone=0,lumen=0,ownsMossboundPick=false)
    val cards=listOf(Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN).map{checkNotNull(MaterialInspection.read(stock,it,Tile.AIR))}
    lateinit var dialog:AlertDialog
    var returned=0
    var trackingOpened=0
    lateinit var decor:View
    var decorAvailable=false
    val transitions=ArrayDeque<String>() // main thread only
    fun remember(line:String) {
        if(transitions.size>=40) transitions.removeFirst()
        transitions.addLast(line)
    }
    fun viewLabel(v:View?):String=when(v) {
        null -> "none"
        is Button -> v.text.toString()
        else -> v.javaClass.simpleName
    }
    fun mainFind(where:View,passes:(View)->Boolean):View? {
        if(passes(where)) return where
        if(where is ViewGroup) for(i in 0 until where.childCount) mainFind(where.getChildAt(i),passes)?.let { return it }
        return null
    }
    fun focusSnapshot():String {
        if(!decorAvailable) return "dialog decor not available"
        val result=StringBuilder()
        runOnMainSync {
            val scroll=mainFind(decor) { it is ScrollView && it.isShown } as? ScrollView
            result.append("windowFocus=${decor.hasWindowFocus()} touchMode=${decor.isInTouchMode} ")
            result.append("focus=${viewLabel(decor.findFocus())} scrollY=${scroll?.scrollY} ")
            result.append("viewport=${scroll?.height} content=${scroll?.getChildAt(0)?.height} ")
            val pending=ArrayDeque<View>().apply { add(decor) }
            var examined=0
            while(pending.isNotEmpty() && examined++<128) {
                val view=pending.removeFirst()
                if(view is Button) {
                    val bounds=Rect()
                    val visible=view.getGlobalVisibleRect(bounds)
                    result.append("[${view.text} id=${view.id} down=${view.nextFocusDownId} up=${view.nextFocusUpId} ")
                    result.append("focused=${view.isFocused} focusable=${view.isFocusable} enabled=${view.isEnabled} ")
                    result.append("visible=$visible bounds=$bounds] ")
                }
                if(view is ViewGroup) for(i in 0 until view.childCount) pending.addLast(view.getChildAt(i))
            }
            result.append("input/focus=${transitions.joinToString(" | ")}")
        }
        return result.toString()
    }
    fun native(label:String):Button?=mainFind(decor){ v ->
        v is Button && (v.text.toString().equals(label,ignoreCase=true) ||
            v.contentDescription?.toString()?.equals(label,ignoreCase=true)==true)
    } as? Button
    fun waitFor(label:String,test:()->Boolean) {
        val end=SystemClock.uptimeMillis()+5_000L
        while(SystemClock.uptimeMillis()<end) {
            var ready=false
            runOnMainSync { ready=test() }
            if(ready) return
            SystemClock.sleep(35L)
        }
        error("Material inspector did not reach $label; ${focusSnapshot()}")
    }
    fun show(startOn:Tile?=null) {
        runOnMainSync {
            val context=ContextThemeWrapper(activity,R.style.VesperFieldworkDialog).apply {
                applyOverrideConfiguration(Configuration(activity.resources.configuration).apply {fontScale=1.6f})
            }
            dialog=materialInspectorDialog(context,cards,
                owns={ it===dialog && dialog.isShowing },
                returnToPack={ returned++; dialog.dismiss() },
                startOn=startOn,chooseTracking=if(startOn==null) null else { _ -> trackingOpened++ })
            dialog.setOnKeyListener { _,key,event ->
                remember("key=$key action=${event.action} source=${event.source} focus=${viewLabel(dialog.currentFocus)}")
                false // observe without intercepting Android's native D-pad dispatch
            }
            dialog.show()
            val density=context.resources.displayMetrics.density
            dialog.window!!.setLayout((300*density).toInt(),(224*density).toInt())
            decor=dialog.window!!.decorView
            decorAvailable=true
            decor.viewTreeObserver.addOnGlobalFocusChangeListener { previous,next ->
                remember("focus ${viewLabel(previous)} -> ${viewLabel(next)}")
            }
        }
        waitFor("attached constrained recipe index") {
            val scroll=mainFind(decor) { it is ScrollView && it.isShown } as? ScrollView
            val row=if(startOn==null) "Earth · 0 carried" else "Choose a recipe to track"
            decor.hasWindowFocus() && native(row)?.resources?.configuration?.fontScale==1.6f &&
                scroll!=null && scroll.getChildAt(0).height>scroll.height
        }
    }
    fun focus(label:String) {
        waitFor("visible keyboard focus on $label") {
            val expected=native(label)
            expected?.isFocused==true && expected.getGlobalVisibleRect(Rect())
        }
    }
    fun down(label:String) {
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
        focus(label)
    }
    fun leaveTouchMode() {
        setInTouchMode(false)
        // Drive the attached dialog into keyboard mode if its ViewRoot has not
        // received the instrumentation touch-mode change yet.
        var touchMode=false
        runOnMainSync { touchMode=decor.hasWindowFocus() && decor.isInTouchMode }
        if(touchMode) sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
        waitFor("focused inspector in keyboard mode") {
            decor.isAttachedToWindow && decor.hasWindowFocus() && !decor.isInTouchMode
        }
    }
    fun seedFocus(label:String) {
        waitFor("attached keyboard focus seed on $label") {
            val row=native(label)
            decor.hasWindowFocus() && !decor.isInTouchMode &&
                row?.isAttachedToWindow==true && row.isFocusable &&
                (row.isFocused || row.requestFocus())
        }
        focus(label)
    }
    fun seedEarthFocus() {
        leaveTouchMode()
        seedFocus("Earth · 0 carried")
    }
    try {
        show()
        seedEarthFocus()
        down("Moss · 0 carried")
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP); focus("Earth · 0 carried")
        down("Moss · 0 carried"); down("Stone · 0 carried"); down("Lumen · 0 carried")
        runOnMainSync {
            val scroll=mainFind(decor) { it is ScrollView && it.isShown } as ScrollView
            check(scroll.scrollY>0) { "Focusing the last row never scrolled the short dialog" }
            val info=checkNotNull(native("Lumen · 0 carried")).createAccessibilityNodeInfo()
            check(info.isClickable && info.isFocusable && info.isVisibleToUser &&
                info.text.toString()=="Lumen · 0 carried" && info.contentDescription.isNullOrEmpty())
        }
        val sameWindow=decor
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER); focus("Back to materials")
        runOnMainSync { check(dialog.isShowing && dialog.window!!.decorView===sameWindow) }
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER); focus("Lumen · 0 carried")
        runOnMainSync { check(dialog.isShowing && dialog.window!!.decorView===sameWindow) }
        down("Return to Field Pack"); down("Close")
        waitFor("both native footer buttons fully visible at 1.6 font scale") {
            listOf("Return to Field Pack","Close").all { label ->
                val button=native(label)
                val bounds=Rect()
                button!=null && button.getGlobalVisibleRect(bounds) &&
                    bounds.height()==button.height && bounds.width()==button.width
            }
        }
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP); focus("Return to Field Pack")
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor("Return action closed only this inspector") {!dialog.isShowing && returned==1}
        show()
        seedEarthFocus()
        down("Moss · 0 carried"); down("Stone · 0 carried"); down("Lumen · 0 carried")
        down("Return to Field Pack"); down("Close")
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor("Close did not dispatch Return") {!dialog.isShowing && returned==1}

        // This is the same startOn route used by Back/Cancel from Related recipes.
        setInTouchMode(false)
        show(Tile.LUMEN)
        focus("Choose a recipe to track")
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor("D-pad reopens related choices rather than leaving material") {
            dialog.isShowing && returned==1 && trackingOpened==1
        }
    } catch(failure:Throwable) {
        // Take the witness while the dialog still owns the window, not after return to launcher.
        runCatching {
            val shot=uiAutomation.takeScreenshot() ?: return@runCatching
            try {
                File(targetContext.filesDir,"genesis-material-inspector-keyboard-failure.png").outputStream().use {
                    shot.compress(Bitmap.CompressFormat.PNG,100,it)
                }
            } finally { shot.recycle() }
        }
        throw failure
    } finally {
        runOnMainSync { runCatching { dialog.dismiss() } }
    }
}
