// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Rect
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import kotlin.math.roundToInt

/** Virtual descendants of the Vulkan field. Only the last proven strip owns hit regions.
 * Android requests and Choreographer publications both run on the main thread.
 */
@Suppress("DEPRECATION") // API 26 needs obtain() and parent-relative bounds.
internal class RoadAccessibility(
    private val host: View,
    private val live: () -> WaterRoad?,
    private val activate: (WaterRoad, Int) -> Boolean,
) : AccessibilityNodeProvider() {
    private val manager = host.context.getSystemService(AccessibilityManager::class.java)
    private data class Zone(val id: Int, val label: String, val bounds: Rect, val side: Int)
    private var zones = emptyList<Zone>()
    private var published: WaterRoad? = null
    var repeats=0L
        private set
    var changes=0L
        private set
    private var shortcutsShown=false
    private val strip = Rect()
    private var focused = 0
    private var hovered = 0

    fun publish(state: WaterRoad?, x: Float = 0f, y: Float = 0f, w: Float = 0f, h: Float = 0f, compact:Boolean=false,ribbon:FieldRibbon?=null) {
        val previous = zones
        val last = published
        val sameStyle=compact==shortcutsShown
        shortcutsShown=compact
        published = if (manager?.isEnabled == true) state else null
        val road = published
        if (road == null) {
            if (zones.isEmpty()) return
            zones = emptyList()
        } else {
            val l = x.roundToInt()
            val t = y.roundToInt()
            val r = (x + w).roundToInt()
            val b = (y + h).roundToInt()
            // The same immutable publication can span several display callbacks.
            // A session or geometry change must take the full layout path.
            if(sameStyle && last===road && strip.left==l && strip.top==t &&
                strip.right==r && strip.bottom==b) {
                repeats++
                return
            }
            strip.set(l, t, r, b)
            // IDs encode the command, not its position. A cached attack cannot become a claim.
            fun zone(start: Float, end: Float, side: Int, label: String = road.prompt()) =
                Zone(road.verb * 4 + side, label,
                    Rect((x + w * start).roundToInt(), t, (x + w * end).roundToInt(), b), side)
            if(ribbon!=null){
                val count=ribbon.items.size
                zones=ribbon.items.mapIndexed { i,key->
                    Zone(key.id,key.label,Rect((x+w*i/count).roundToInt(),t,(x+w*(i+1)/count).roundToInt(),b),key.side)
                } + listOfNotNull(road.roots?.takeIf { it.open }?.let {
                    Zone(45000,it.title+"  "+it.detail+"  "+it.status,Rect(strip),0)
                })
            } else if(compact && road.quietTrail) {
                val n=road.shortcutCount
                zones=List(n) { i ->
                    val side=road.shortcut(i)
                    val title=if(side==17)"Actions" else road.command(side)
                    val id=if(side==17)46000 else 1000+road.slot(side)*128+side*16+(road.wild?.get(11)?:0)
                    Zone(id,title,Rect((x+w*i/n).roundToInt(),t,(x+w*(i+1)/n).roundToInt(),b),side)
                }
            } else {
                val extra=if(road.extra) (3..5).mapNotNull { side ->
                    val v=road.slot(side)
                    if(v==0)null else Zone(1000+v*128+side*16+(road.wild?.get(11)?:0),road.command(side),
                        Rect((x+w*(side-3)/3).roundToInt(),b,(x+w*(side-2)/3).roundToInt(),(y+h*2).roundToInt()),side)
                } else emptyList()
                val roots=road.roots
                val menu=if(roots!=null && roots.dead)(6 until 10+roots.tabCount).mapNotNull{ side->
                    val target=roots.navigation(side)
                    if(!roots.enabled(target))null else {
                        val count=if(side>=10)roots.tabCount else 4
                        val i=side-if(side>=10)10 else 6
                        val start=if(side>=10)2 else 1
                        val v=if(side>=10)target else roots.verb(side)
                        Zone(40000+v,roots.label(side),Rect((x+w*i/count).roundToInt(),(y+h*start).roundToInt(),
                            (x+w*(i+1)/count).roundToInt(),(y+h*(start+1)).roundToInt()),target)
                    }
                }else emptyList()
                zones = if(roots?.open==true) menu + Zone(45000,roots.title+"  "+roots.detail+"  "+roots.status,Rect(strip),0)
                else when {
                    road.verb == 46 -> listOfNotNull(
                        if (road.accepts(.25f)) zone(0f,.5f,1,road.socket(1)) else null,
                        zone(.5f,1f,2,road.socket(2)))
                    road.verb == 8 -> listOf(zone(0f, .5f, 1, "Left rune I. " + road.prompt()),
                        zone(.5f, 1f, 2, "Right rune II. " + road.prompt()))
                    road.fighting && road.accepts(.2f) -> listOf(zone(0f, .4f, 1))
                    road.fighting && road.accepts(.8f) -> listOf(zone(.6f, 1f, 2))
                    road.fighting && road.accepts(.5f) -> listOf(zone(.4f, .6f, 2))
                    else -> listOf(zone(0f, 1f, 2))
                } + extra + menu
            }
        }
        // Always publish the current command revision. Repeating a subtree
        // event for an unchanged strip invalidates the service cache in the
        // middle of a gesture. Compare clickability too, even with equal text.
        if(last!=null && road!=null && last.session==road.session && sameStyle &&
            previous==zones && zones.all { last.permits(it.side)==road.permits(it.side) }) {
            zones=previous
            repeats++
            return
        }
        changes++
        if (focused != 0 && zones.none { it.id == focused }) clearFocus()
        if (hovered != 0 && zones.none { it.id == hovered }) hover(0)
        if (manager?.isEnabled == true) {
            val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            event.contentChangeTypes = AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE
            host.sendAccessibilityEventUnchecked(event)
        }
    }

    private fun current(): WaterRoad? = published?.takeIf { it === live() }

    override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo? {
        val road = current()
        if (id == HOST_VIEW_ID) {
            return AccessibilityNodeInfo.obtain(host).apply {
                host.onInitializeAccessibilityNodeInfo(this)
                if (road != null) zones.forEach { addChild(host, it.id) }
            }
        }
        if (road == null) return null
        val z = zones.firstOrNull { it.id == id } ?: return null
        val visible = Rect()
        if (!host.getLocalVisibleRect(visible) || !visible.intersect(z.bounds)) return null
        val origin = IntArray(2)
        host.getLocationOnScreen(origin)
        return AccessibilityNodeInfo.obtain().apply {
            setSource(host, id)
            setParent(host)
            packageName = host.context.packageName
            className = if (road.permits(z.side)) "android.widget.Button" else "android.widget.TextView"
            text = z.label
            isVisibleToUser = true
            isEnabled = true
            isAccessibilityFocused = id == focused
            addAction(if (isAccessibilityFocused) AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                else AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
            isClickable = road.permits(z.side)
            if (isClickable) addAction(AccessibilityNodeInfo.ACTION_CLICK)
            setBoundsInParent(visible)
            visible.offset(origin[0], origin[1])
            setBoundsInScreen(visible)
        }
    }

    override fun findFocus(focus: Int): AccessibilityNodeInfo? =
        if (focus == AccessibilityNodeInfo.FOCUS_ACCESSIBILITY && focused != 0)
            createAccessibilityNodeInfo(focused) else null

    override fun performAction(id: Int, action: Int, arguments: Bundle?): Boolean {
        if (id == HOST_VIEW_ID) return host.performAccessibilityAction(action, arguments)
        if (action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS && id == focused)
            return clearFocus()
        val road = current() ?: return false
        val zone = zones.firstOrNull { it.id == id } ?: return false
        return when (action) {
            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                if (focused == id) return false
                clearFocus()
                focused = id
                send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                true
            }
            AccessibilityNodeInfo.ACTION_CLICK -> {
                if (!road.permits(zone.side) || !activate(road, zone.side)) return false
                send(id, AccessibilityEvent.TYPE_VIEW_CLICKED)
                true
            }
            else -> false
        }
    }

    fun explore(event: MotionEvent): Boolean {
        if (manager?.isTouchExplorationEnabled != true) return false
        val id = when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_EXIT -> 0
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE ->
                if (current() == null) 0 else zones.firstOrNull {
                    it.bounds.contains(event.x.toInt(), event.y.toInt())
                }?.id ?: 0
            else -> return false
        }
        val handled = id != 0 || hovered != 0
        hover(id)
        return handled
    }

    private fun hover(id: Int) {
        if (id == hovered) return
        if (id != 0) send(id, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
        if (hovered != 0) send(hovered, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
        hovered = id
    }

    private fun clearFocus(): Boolean {
        if (focused == 0) return false
        send(focused, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
        focused = 0
        return true
    }

    private fun send(id: Int, type: Int) {
        if (manager?.isEnabled != true) return
        val event = AccessibilityEvent.obtain(type)
        event.setSource(host, id)
        event.packageName = host.context.packageName
        val z = zones.firstOrNull { it.id == id }
        event.className = if (published?.actionable == true) "android.widget.Button" else "android.widget.TextView"
        z?.let { event.text.add(it.label) }
        event.isEnabled = true
        host.parent?.requestSendAccessibilityEvent(host, event)
    }
}
