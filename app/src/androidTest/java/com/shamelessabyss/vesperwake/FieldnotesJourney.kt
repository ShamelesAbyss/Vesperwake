// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ScrollView
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Bloom's reopened expedition has already crafted and equipped item 15.
 * Only use visible Gear controls. WorldLane reads the paused expedition. */
internal object FieldnotesJourney {
    fun verify(test: Instrumentation, activity: MainActivity, rt: EidolithNativeRuntime, sid: Long): String {
        val pkg = test.targetContext.packageName
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT && pkg == "com.shamelessabyss.vesperwake.qa.river")
        val ui = test.uiAutomation
        val lesson = checkNotNull(Fieldnotes.forItem(15))
        check(lesson.name == "Snare" && lesson.steps.size == 3 && lesson.steps.toSet().size == 3)
        val weapon = kitItemName(15)
        val card = "$weapon, Worn, equipped"
        val study = "Study $weapon"
        val close = "Close technique"
        val keys = (1..3).map { "Technique step $it of 3" }

        fun inventory(): List<Long> {
            val query = FutureTask {
                val stock = IntArray(6)
                val ore = IntArray(4)
                val meta = LongArray(4)
                check(rt.worldReadSnapshot(DoubleArray(3), stock, meta) == 0 && rt.worldMineralState(ore))
                fun page(n: Int) = IntArray(28).also {
                    check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0 && it[0] == RootsPanel.QUERY)
                }
                val kit = page(5)
                val book = page(7)
                check(kit[21] == 15 && kit[17].hasKit(15) && book[17] and 65536 != 0)
                // Include the native tick, complete Kit and pattern pages
                // (including revisions, ammo and cursor), ores and tiles.
                listOf(meta[0]) + (kit + book + ore + stock).map(Int::toLong)
            }
            activity.afterWorldLaneForDebug(query)
            return query.get(5, TimeUnit.SECONDS)
        }

        fun visible(): List<AccessibilityNodeInfo> {
            val root = ui.rootInActiveWindow ?: return emptyList()
            if (root.packageName?.toString() != pkg) return emptyList()
            val queue = java.util.ArrayDeque<AccessibilityNodeInfo>()
            val frame = ArrayList<AccessibilityNodeInfo>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                if (node.isVisibleToUser && !Rect().also { node.getBoundsInScreen(it) }.isEmpty) frame.add(node)
                for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
            }
            return frame
        }
        fun List<AccessibilityNodeInfo>.key(name: String) = singleOrNull {
            it.isEnabled && it.isClickable && it.contentDescription?.toString() == name
        }
        fun await(label: String, scroll: Boolean = false, ready: (List<AccessibilityNodeInfo>) -> Boolean) {
            val limit = SystemClock.uptimeMillis() + 8000
            var next = SystemClock.uptimeMillis() + 400
            while (SystemClock.uptimeMillis() < limit) {
                val frame = visible()
                if (ready(frame)) return
                if (scroll && SystemClock.uptimeMillis() >= next) {
                    frame.firstOrNull { it.className?.toString() == ScrollView::class.java.name && it.isScrollable }
                        ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    next = SystemClock.uptimeMillis() + 400
                }
                SystemClock.sleep(65)
            }
            error("Fieldnotes did not present $label")
        }
        fun click(name: String, scroll: Boolean = false) = await(name, scroll) {
            it.key(name)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
        await(card, scroll = true) { it.key(card) != null }
        val before = inventory()
        click(card, scroll = true)
        await(study, scroll = true) { it.key(study)?.isSelected == false }
        click(study)
        for (step in keys.indices) {
            if (step != 0) click(keys[step])
            await(keys[step]) { frame ->
                frame.key(close)?.isSelected == true &&
                    keys.indices.all { frame.key(keys[it])?.isSelected == (it == step) } &&
                    frame.mapNotNull { it.text?.toString() }.filter { it in lesson.steps } == listOf(lesson.steps[step])
            }
        }
        click(close)
        await("collapsed Snare card") { frame ->
            frame.key(study)?.isSelected == false && frame.key(close) == null &&
                keys.none { frame.key(it) != null } && frame.none { it.text?.toString() in lesson.steps }
        }
        check(inventory() == before) { "Fieldnotes advanced the world or changed the equipped Kit or supplies" }
        return "FIELDNOTES_PASS worn=15 lesson=Snare steps=1,2,3 captions=3 closed=1 paused=1 gear=unchanged stock=unchanged"
    }
}
