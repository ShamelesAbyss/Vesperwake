// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo

/** Pack and Market pause the simulation. Resolve touch targets against the
 * current visible window and wait for settled insets using wall time. */
internal class BankJourney(
    private val test: Instrumentation,
    private val finger: (Int,Float,Float)->Unit,
    private val report: (String)->Unit
) {
    private fun now() = SystemClock.uptimeMillis()
    private fun waitFor(name:String, ms:Long=9_000, ready:()->Boolean) {
        val end = now()+ms
        do {
            if(ready())return
            SystemClock.sleep(28)
        } while(now()<end)
        error("Missing bank journey control: $name")
    }
    private fun search(match:(AccessibilityNodeInfo)->Boolean):AccessibilityNodeInfo? {
        val window=test.uiAutomation.rootInActiveWindow ?: return null
        if(window.packageName?.toString()!=test.targetContext.packageName)return null
        val q=java.util.ArrayDeque<AccessibilityNodeInfo>()
        q.add(window)
        while(q.isNotEmpty()) {
            val n=q.removeFirst()
            if(n.isVisibleToUser && match(n))return n
            for(i in 0 until n.childCount)n.getChild(i)?.let(q::add)
        }
        return null
    }
    private fun has(label:String,button:Boolean=false)=search {
        it.text?.toString()==label && it.isClickable==button
    }!=null
    private fun bounds(n:AccessibilityNodeInfo)=Rect().also { n.getBoundsInScreen(it) }
    private fun row(name:String,tap:Boolean=true,up:Boolean=false) {
        fun match(n:AccessibilityNodeInfo) = n.isClickable==tap && n.isEnabled &&
            (n.text?.toString()==name || n.contentDescription?.toString()==name)
        fun scroll(n:AccessibilityNodeInfo)=n.isScrollable && n.className=="android.widget.ScrollView"
        var previous:Rect?=null
        var backward=up
        var since=now()
        var nextSwipe=now()+500
        waitFor(name) {
            val n=search { match(it) && it.refresh() && it.isVisibleToUser && match(it) }
            val pane=if(n==null)search(::scroll) else
                generateSequence(n.parent){it.parent}.firstOrNull(::scroll)
            val viewport=pane?.let(::bounds)
            val rect=n?.let(::bounds)?.takeIf {
                (viewport==null || it.intersect(viewport)) &&
                    it.height()>=8*test.targetContext.resources.displayMetrics.density
            }
            if(previous!=rect) { previous=rect; since=now() }
            if(rect!=null)return@waitFor !tap || now()-since>=ViewConfiguration.getDoubleTapTimeout()+35
            if(pane!=null && viewport!=null && now()>=nextSwipe) {
                val moves=pane.actionList
                val canBack=AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD in moves
                val canForward=AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD in moves
                if(canBack!=canForward)backward=canBack
                val x=viewport.exactCenterX()
                val span=viewport.height()*(if(backward) -.48f else .48f)
                val y=viewport.exactCenterY()+span/2
                finger(MotionEvent.ACTION_DOWN,x,y)
                try {
                    for(i in 1..7) {
                        SystemClock.sleep(24)
                        finger(MotionEvent.ACTION_MOVE,x,y-span*i/7)
                    }
                    repeat(3) {
                        SystemClock.sleep(40)
                        finger(MotionEvent.ACTION_MOVE,x,y-span)
                    }
                } finally { finger(MotionEvent.ACTION_UP,x,y-span) }
                nextSwipe=now()+500
            }
            false
        }
        val hit=checkNotNull(previous)
        report((if(tap)"tap " else "screen ")+name+" "+hit)
        if(tap) {
            finger(MotionEvent.ACTION_DOWN,hit.exactCenterX(),hit.exactCenterY())
            finger(MotionEvent.ACTION_UP,hit.exactCenterX(),hit.exactCenterY())
        }
    }

    fun open(name:String) {
        row("Pack")
        waitFor("Pack actions") { has("Actions",true) || has("More",true) }
        if(!has("Actions",true)) {
            row("More")
            waitFor("More destinations") { has("Back",true) }
        }
        row("Actions")
        waitFor("drawer") { has("Quick actions") }
        row(name)
    }

    /** At full life 173 is a sale. It never appears on a field hit box. */
    fun sellSupper(photo:(String)->Unit) {
        open("Market")
        waitFor("live Market") { has("Market") && has("Bank keeper\nRiver market") }
        row("Sell")
        row("Cooked fish  ·  1 catch\nEarn 125 copper")
        row("Receive 125 copper",tap=false)
        row("Balance after trade  ·  125 copper",tap=false)
        photo("bite-supper")
        row("Confirm trade")
        waitFor("verified sale",15_000) {
            check(!has("Confirmed · save unverified, stay here and retry") &&
                !has("No change · review the fresh offer"))
            has("Confirmed · saved")
        }
        row("Purse  ·  125 copper",tap=false)
        row("Close",up=true)
    }
}
