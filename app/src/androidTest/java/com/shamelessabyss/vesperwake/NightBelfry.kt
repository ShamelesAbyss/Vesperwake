// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.sign

/** Tiny 142, Wind Bells. Android QA only. Uses rendered poses and Android labels
 * for observation. Every gameplay input is a touchscreen event. */
internal class NightBelfry(
    private val test: Instrumentation,
    private val activity: MainActivity,
    private val field: View,
    private val floor: View
) {
    private val ui = test.uiAutomation
    private val pose = AtomicReference<DrawnPrisma>()
    private val area = Rect()
    private var radius = 0f
    private val folder = File(test.targetContext.filesDir, "journey")
    private val stamp = "bell-" + System.currentTimeMillis()
    private val log = File(folder, "$stamp.tsv")
    private var stage = "boot"
    private fun now() = SystemClock.uptimeMillis()
    private fun frame() = checkNotNull(pose.get())
    private fun report(message: String) {
        val p = pose.get()
        val row = "${now()}\t${p?.tick}\t${p?.x}\t${p?.y}\t${p?.moss}\t${p?.lumen}\t$stage\t$message"
        android.util.Log.i("NightBelfry", row)
        log.appendText(row + "\n")
    }
    private fun photo(name: String, image: Bitmap = checkNotNull(ui.takeScreenshot())) {
        try {
            File(folder, "$stamp-$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { image.recycle() }
        report("image $stamp-$name.png")
    }
    private fun until(what: String, ms: Long = 9000, ok: () -> Boolean) {
        val end = now() + ms
        do {
            if (ok()) return
            SystemClock.sleep(28)
        } while (now() < end)
        error("Timed out on $what at $stage")
    }
    private fun advance(ticks: Long) {
        val end = frame().tick + ticks
        until("$ticks rendered ticks") { frame().tick >= end }
    }

    private data class Label(val name: String, val rect: Rect)
    private fun find(clickable: Boolean, matches: (String) -> Boolean): Label? {
        val start = ui.rootInActiveWindow ?: return null
        if (start.packageName?.toString() != test.targetContext.packageName) return null
        val queue = java.util.ArrayDeque<AccessibilityNodeInfo>()
        queue.add(start)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            fun label() = n.text?.toString()?.takeIf(matches) ?: n.contentDescription?.toString().orEmpty()
            if (n.isVisibleToUser && matches(label()) && n.refresh() && n.isVisibleToUser &&
                matches(label()) && (!clickable || n.isEnabled && n.isClickable)) {
                val bounds = Rect()
                n.getBoundsInScreen(bounds)
                if (!bounds.isEmpty) return Label(label(), bounds)
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::add)
        }
        return null
    }
    private fun prompt(name: String): Label {
        var button: Label? = null
        var since = 0L
        until(name) {
            val fresh = find(true) { it == name }
            if (button != fresh) {
                button = fresh
                since = frame().tick
            }
            // A tower may wait until the kite leaves its arch.
            // Pause controls must also work when the simulation has stopped.
            fresh != null && (stage == "save" || frame().tick - since >= 3)
        }
        return checkNotNull(button)
    }
    private fun text(part: String) {
        var seen: Label? = null
        until(part, 15000) {
            seen = find(false) { part in it }
            seen != null
        }
        report("screen ${checkNotNull(seen).name}")
    }

    private var down = 0L
    private var lastX = 0f
    private var lastY = 0f
    private fun finger(type: Int, x: Float = lastX, y: Float = lastY) {
        val time = now()
        if (type == MotionEvent.ACTION_DOWN) down = time
        val ev = MotionEvent.obtain(down, time, type, x, y, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        try { check(ui.injectInputEvent(ev, false)) } finally { ev.recycle() }
        lastX = x
        lastY = y
    }
    private fun tap(name: String) {
        val hit = prompt(name).rect
        report("tap $name $hit")
        finger(MotionEvent.ACTION_DOWN, hit.exactCenterX(), hit.exactCenterY())
        finger(MotionEvent.ACTION_UP)
        if (stage != "save") advance(7)
    }



    private val seed = 142L
    private val groundX = -194.5
    private val upperX = -191.5
    private val brace = "Brace vane   /   1 block"
    private val gust = "Ride updraft"

    // Read the exact two paid tile sockets in the normal VPC1 edit journal.
    // The slot is written exclusively by the game's own Save button.
    private fun verifySlot(earned: Boolean) {
        val bytes = File(test.targetContext.filesDir, "vesperwake-world-slot-1.bin").readBytes()
        val b = ByteBuffer.wrap(bytes)
        val start = 38
        fun crc(from: Int, end: Int) {
            val actual = CRC32().apply { update(bytes, from, end - from - 4) }
            check(actual.value.toInt() == b.getInt(end - 4))
        }
        check(b.int == 0x56504331 && b.getShort(6).toInt() == 4 &&
            b.getLong(24) == seed && b.get(32).toInt() == 0)
        crc(0, bytes.size)
        val end = start + b.getInt(34)
        check(end in start + 74..bytes.size - 4)
        check(b.getInt(start) == 0x56535052 && b.getLong(start + 8) == seed)
        crc(start, end)
        val count = b.getInt(start + 57)
        check(count in 0..8192 && start + 61 + count * 9 <= end - 4)
        val moss = b.getInt(start + 41)
        fun socket(x: Int, y: Int) = (0 until count).any {
            val at = start + 61 + 9 * it
            b.getInt(at) == x && b.getInt(at + 4) == y && b.get(at + 8).toInt() == 1
        }
        val low = socket(-196, -9)
        val high = socket(-193, -48)
        report("VPC1 CRCs=ok seed=$seed terrain=4 edits=$count moss=$moss lower=$low upper=$high")
        check(low == earned && high == earned && moss == 0)
        if (earned) {
            check(abs(b.getDouble(start + 16) - upperX) < .31)
            check(abs(b.getDouble(start + 24) + 47.72) < .085)
        }
    }

    private fun gather() {
        stage = "masonry"
        val initial = frame()
        check(initial.mineMode && abs(initial.x - (-207.5)) < .1)
        check(initial.moss == 0 && initial.lumen == 0)
        // The same ray crosses the upper face of the nearest moss and
        // the exposed side of its neighbour. Never cut the standing tile.
        val x = area.left + .65f * area.width()
        val y = area.top + .67f * area.height()
        finger(MotionEvent.ACTION_DOWN, x, y)
        try {
            finger(MotionEvent.ACTION_MOVE, x - .83f * radius, y + .62f * radius)
            until("two hand-mined moss", 18000) { frame().moss >= 2 }
        } finally { finger(MotionEvent.ACTION_UP) }
        advance(8)
        check(frame().moss == 2 && frame().lumen == 0 && frame().grounded)
        report("two moss from the west ledge")
        photo("moss")
    }

    private fun steer(target: Double) {
        val x = area.left + .1932f * area.width()
        val y = area.top + .85f * area.height()
        repeat(3) {
            if (abs(frame().x - target) < .19) return
            finger(MotionEvent.ACTION_DOWN, x, y)
            try {
                var previous = 0f
                val deadline = now() + 16000
                while (true) {
                    // Use one presented pose for both the release decision and
                    // the direction. Another frame can arrive between reads.
                    val gap = target - frame().x
                    if (abs(gap) < .085) break
                    check(now() < deadline) { "Missed the bell at $target" }
                    // On the lower lip, delayed UP can carry the Hero back
                    // onto the step. Ease the same stick into its fine range.
                    // The upper crossing still has its original flight window.
                    val strength = when {
                        target == groundX && abs(gap) <= .80 -> .29f
                        target == groundX && abs(gap) <= 2.20 -> .49f
                        abs(gap) > 1.40 -> 1f
                        abs(gap) > .60 -> .60f
                        else -> .405f
                    } * gap.sign.toFloat()
                    if (previous != strength) {
                        finger(MotionEvent.ACTION_MOVE, x + radius * strength, y)
                        previous = strength
                    }
                    SystemClock.sleep(9)
                }
            } finally { finger(MotionEvent.ACTION_UP) }
            advance(5)
            if (target == groundX) {
                var stopped = frame()
                until("lower stick released", 2500) {
                    val p = frame()
                    if (p.x != stopped.x) stopped = p
                    p.tick - stopped.tick >= 2
                }
                report("lower approach ${it+1} target=$target gap=${target-stopped.x}")
            }
        }
        check(abs(frame().x - target) < .28) { "Missed $target after three releases at ${frame().x}" }
    }

    private fun install(remaining: Int) {
        // At the bottom the kite controls a short permission window.
        // Re-read a fresh label and retry only after an unpaid tap.
        repeat(3) {
            tap(brace)
            if (frame().moss == remaining) {
                prompt(gust)
                report("paid vane remaining=$remaining")
                return
            }
            check(frame().moss == remaining + 1)
        }
        error("Could not brace the bell")
    }

    private fun landed(target: Double, row: Int): Boolean {
        val p = frame()
        return p.grounded && abs(p.x - target) < .31 && abs(p.y + .72 - row) < .085
    }

    private fun climb() {
        stage = "ground"
        steer(groundX)
        until("lower bell footing") { landed(groundX, -7) }
        prompt(brace)
        photo("ground")
        install(1)
        photo("braced")
        stage = "ascent"
        tap(gust)
        until("wind rising") { frame().y < -11 && !frame().grounded }
        report("lift from ground")
        // Capture on the way up. PNG encoding must not block steering.
        val rising = checkNotNull(ui.takeScreenshot())
        try {
            until("clear of the sky shelf", 18000) { frame().y <= -50.7 }
            report("turn east three columns")
            steer(upperX)
            until("upper bell landing", 12000) { landed(upperX, -47) }
        } finally { photo("ascent", rising) }
        stage = "landing"
        check(frame().moss == 1)
        prompt(brace)
        photo("landing")
        install(0)
        photo("upper")
    }

    private fun ride(reopened: Boolean) {
        stage = if (reopened) "reopened" else "reward"
        until("paid sky footing") { landed(upperX, -47) }
        check(frame().moss == 0)
        prompt(gust)
        if (reopened) photo("reopened")
        tap(gust)
        until("second wind above the sky bell") { frame().y < -60 && !frame().grounded }
        report("upper gust gained at least 12 rows reopened=$reopened")
        photo(if (reopened) "reopened-reward" else "reward")
        until("return to sky bell", 15000) { landed(upperX, -47) }
        prompt(gust)
        photo(if (reopened) "returned-cold" else "returned")
    }

    private fun save() {
        stage = "save"
        tap("Pause")
        text("Resume expedition")
        tap("Save")
        text("Saved and verified.")
        verifySlot(true)
        report("manual save verified")
        photo("saved")
        tap("Resume expedition")
        advance(5)
    }

    fun run(reopened: Boolean) {
        val ctx = test.targetContext
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT &&
            ctx.packageName == "com.shamelessabyss.vesperwake.qa.river")
        check(ctx.getSharedPreferences("vesper_worlds_v1", 0).getString("active", null) == "ONE")
        folder.mkdirs()
        log.writeText("uptime_ms\ttick\tx\ty\tmoss\tlumen\tstage\tevent\n")
        test.runOnMainSync {
            val pos = IntArray(2)
            check(!activity.isFinishing && field.isAttachedToWindow)
            field.getLocationOnScreen(pos)
            area.set(pos[0], pos[1], pos[0] + field.width, pos[1] + field.height)
            floor.getLocationOnScreen(pos)
            area.bottom = pos[1]
            radius = minOf(ControlStore(ctx).read().sizeDp * field.resources.displayMetrics.density,
                area.width() * .14f, area.height() * .17f)
            field.setTag(R.id.vesper_prisma_proof, pose)
        }
        try {
            until("live grounded pose", 15000) { pose.get()?.grounded == true }
            check(frame().nativeSeed == seed && frame().profile == 0)
            verifySlot(reopened)
            if (!reopened) {
                gather()
                climb()
            }
            ride(reopened)
            if (!reopened) save()
            report("complete seed=$seed reopened=$reopened")
        } catch (t: Throwable) {
            report("failed $t")
            runCatching { photo("failure") }
            throw t
        } finally {
            test.runOnMainSync { field.setTag(R.id.vesper_prisma_proof, null) }
        }
    }
}
