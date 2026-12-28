// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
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
        fun await(label: String, scroll: Boolean = false, back: Boolean = false,
                  ready: (List<AccessibilityNodeInfo>) -> Boolean) {
            val limit = SystemClock.uptimeMillis() + 8000
            var next = SystemClock.uptimeMillis() + 400
            while (SystemClock.uptimeMillis() < limit) {
                val frame = visible()
                if (ready(frame)) return
                if (scroll && SystemClock.uptimeMillis() >= next) {
                    val direction = if (back) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    frame.firstOrNull { it.className?.toString() == ScrollView::class.java.name && it.isScrollable }
                        ?.performAction(direction)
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

        // All gear includes the Maul pattern even when the Hero only carries
        // the halberd. Card order changes with stock, so find it by name.
        val (heel, vault) = Fieldnotes.lessons(16)
        check(heel.name == "Heelstrike" && vault.name == "Bellvault")
        val captions = heel.steps + vault.steps
        check(captions.toSet().size == 6)
        val maul = kitItemName(16)
        fun backToGear() = await("Back to Gear", scroll = true, back = true) { frame ->
            frame.singleOrNull { it.isEnabled && it.isClickable && it.text?.toString() == "Back" }
                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
        // Wait for the actual button to stop moving after a page reveal.
        // The tap is sent to its visible screen bounds, independent of DPI.
        fun touch(name: String, back: Boolean = false) {
            val hit = Rect()
            await(name, scroll = true, back = back) { frame ->
                val bounds = Rect()
                frame.key(name)?.getBoundsInScreen(bounds)
                frame.firstOrNull { it.className?.toString() == ScrollView::class.java.name }?.let { body ->
                    val viewport = Rect()
                    body.getBoundsInScreen(viewport)
                    if (!bounds.intersect(viewport)) bounds.setEmpty()
                }
                val stable = !bounds.isEmpty && bounds == hit
                hit.set(bounds)
                stable
            }
            val down = SystemClock.uptimeMillis()
            for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    hit.exactCenterX(), hit.exactCenterY(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { check(ui.injectInputEvent(event, false)) } finally { event.recycle() }
            }
        }
        fun caption(page: Technique, step: Int) {
            await("${page.name} step ${step + 1}", scroll = true) { frame ->
                frame.key(keys[step])?.isSelected == true &&
                    keys.indices.none { it != step && frame.key(keys[it])?.isSelected == true } &&
                    frame.mapNotNull { it.text?.toString() }.filter { it in captions } == listOf(page.steps[step])
            }
        }
        backToGear()
        await("Maul pattern", scroll = true) { frame ->
            frame.singleOrNull {
                it.isEnabled && it.isClickable && it.contentDescription?.toString()?.startsWith("$maul, ") == true
            }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
        touch("Study $maul")
        caption(heel, 0)
        touch(keys[1])
        caption(heel, 1)
        touch("Study ${vault.name}")
        for (step in keys.indices) {
            if (step != 0) touch(keys[step])
            caption(vault, step)
        }
        check(inventory() == before) { "Reading Bellvault altered the paused expedition" }
        touch("Study ${heel.name}")
        caption(heel, 0)
        touch(close, back = true)
        await("collapsed Maul card", scroll = true) { it.key("Study $maul")?.isSelected == false }
        backToGear()
        await("worn halberd", scroll = true, back = true) {
            it.key(card)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
        await("restored Snare card", scroll = true) { frame ->
            frame.key(study)?.isSelected == false && frame.key(close) == null &&
                keys.none { frame.key(it) != null } &&
                frame.none { it.text?.toString() in captions || it.text?.toString() in lesson.steps }
        }
        check(inventory() == before) { "Turning the Maul pages changed the equipped Kit or supplies" }
        test.sendStatus(1, Bundle().apply {
            putString("stage", "INK_FIELDNOTES_PASS worn=15 pattern=16 lessons=Heelstrike,Bellvault,Heelstrike " +
                "steps=1,2,3 reset=1 snare=restored paused=1 gear=unchanged stock=unchanged")
        })
        return "FIELDNOTES_PASS worn=15 lesson=Snare steps=1,2,3 captions=3 closed=1 paused=1 gear=unchanged stock=unchanged"
    }
}
