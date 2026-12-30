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

/** Tiny 122 and 117. Android QA only. Uses rendered poses and Android labels
 * for observation. Every gameplay input is a touchscreen event. */
internal class NightCoast(
    private val test: Instrumentation,
    private val field: View,
    private val floor: View,
    private val seed: Long
) {
    private val ui = test.uiAutomation
    private val pose = AtomicReference<DrawnPrisma>()
    private val area = Rect()
    private var radius = 0f
    private val folder = File(test.targetContext.filesDir, "journey")
    private val stamp = "coast-$seed-" + System.currentTimeMillis()
    private val log = File(folder, "$stamp.tsv")
    private var stage = "boot"
    private fun now() = SystemClock.uptimeMillis()
    private fun frame() = checkNotNull(pose.get())
    private fun report(message: String) {
        val p = pose.get()
        val row = "${now()}\t${p?.tick}\t${p?.x}\t${p?.y}\t${p?.moss}\t${p?.lumen}\t$stage\t$message"
        android.util.Log.i("NightCoast", row)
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
            // Let the newly published catch settle in its action slot.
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


    private val aurora get() = seed == 122L
    private val sea get() = if (aurora) "Auroral Sea" else "Dreadtide"
    private val slot get() = File(test.targetContext.filesDir, "vesperwake-world-slot-1.bin")

    // The stock and ore receipts are read only. DrawnPrisma exposes tile stocks,
    // but copper ore lives in the VSPR v5 tail. Verify both CRCs on disk and
    // re-save the reopened session through the same Pause button to check it.
    private fun verifySlot(earned: Boolean) {
        val bytes = slot.readBytes()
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
        val version = b.getInt(start + 4)
        check(version in 3..5)
        val copper = if (version == 5) b.getInt(end - 12) else 0
        val moss = b.getInt(start + 41)
        val lumen = b.getInt(start + 53)
        val column = b.getDouble(start + 16)
        report("slot seed=$seed terrain=4 VSPR=$version CRCs=ok x=$column moss=$moss lumen=$lumen copperOre=$copper")
        if (earned) {
            check(column in 384.0..<385.0)
            check(moss == if (aurora) 1 else 0)
            check(lumen == if (aurora) 2 else 0)
            check(copper == if (aurora) 0 else 1)
        } else check(moss == 0 && lumen == 0 && copper == 0)
    }

    private fun gather() {
        stage = "bait"
        val initial = frame()
        check(initial.mineMode && abs(initial.x - 371.5) < .1)
        check(initial.moss == 0 && initial.lumen == 0)
        // The same ray crosses the upper face of the nearest moss and
        // the exposed side of its neighbour. Never cut the standing tile.
        val x = area.left + .65f * area.width()
        val y = area.top + .67f * area.height()
        // Rain can regrow the first cut while the thumb is still down.
        // Rust checks on multiples of 60 ticks. Start early in a period
        // so the rendered pose and the release have time to catch up.
        var start = initial
        until("start of a bait harvesting window") {
            start = frame()
            start.tick % 60L < 15L
        }
        finger(MotionEvent.ACTION_DOWN, x, y)
        try {
            // A 40% stroke reaches both moss cells but ends above the earth.
            // A longer ray can drill through to a third patch if rendering lags.
            finger(MotionEvent.ACTION_MOVE, x - .32f * radius, y + .24f * radius)
            until("two hand-mined moss", 18000) { frame().moss >= 2 }
        } finally {
            finger(MotionEvent.ACTION_UP)
            val release = frame()
            report("bait hold ticks=${start.tick}..${release.tick} phase=${start.tick % 60L} " +
                "ms=${now() - down} moss=${start.moss}->${release.moss}")
        }
        advance(8)
        check(frame().moss == 2 && frame().lumen == 0 && frame().grounded)
        report("two moss from the inland ledge")
        photo("bait")
    }

    // Both Tiny coasts share the same dry lip. The cave underneath has
    // another walkable floor in column 384, nine rows below the fishery.
    private fun onShore(p: DrawnPrisma) =
        p.grounded && p.x in 384.08..384.73 && p.y in 7.25..7.31

    private fun walk() {
        stage = "shore"
        val x = area.left + .1932f * area.width()
        val y = area.top + .85f * area.height()
        // Brake before the edge. A late rendered pose can skip a narrow
        // arrival window. Never steer back to the same x through the sea.
        finger(MotionEvent.ACTION_DOWN, x, y)
        try {
            var previous = 0f
            until("dry lip of $sea", 22000) {
                val p = frame()
                val strength = when {
                    p.x < 379.5 -> 1f
                    p.x < 382.4 -> .50f
                    p.x < 383.55 -> .37f
                    else -> .29f
                }
                if (p.x >= 384.15) return@until true
                if (previous != strength) {
                    finger(MotionEvent.ACTION_MOVE, x + radius * strength, y)
                    previous = strength
                    report("coast stroke=$strength tick=${p.tick} x=${p.x} y=${p.y}")
                }
                false
            }
        } finally { finger(MotionEvent.ACTION_UP) }
        advance(9)
        report("released left stick")
        val stop = frame()
        advance(4)
        val p = frame()
        check(onShore(stop) && onShore(p) && abs(p.x - stop.x) < .001) {
            "Missed dry lip of $sea at ${p.x},${p.y} after release at ${stop.x},${stop.y}"
        }
    }

    private fun land(action: String, resultMoss: Int, resultLumen: Int) {
        tap("Cast line")
        // The accessible offer can lead the compositor by a few frames.
        // Let it settle, then resolve its live position again before input.
        prompt(action)
        advance(9)
        val hit = prompt(action).rect
        report("live $action $hit")
        // Do not spend a short bite encoding a PNG. Get the actual offer
        // frame, inject the touch, then compress the screenshot.
        val offer = checkNotNull(ui.takeScreenshot())
        try {
            finger(MotionEvent.ACTION_DOWN, hit.exactCenterX(), hit.exactCenterY())
            finger(MotionEvent.ACTION_UP)
        } finally { photo("offer-$stage", offer) }
        until("paid $action") { frame().moss == resultMoss && frame().lumen == resultLumen }
        report("accepted $action")
        advance(8)
        photo("landed-$stage")
    }

    private fun fish() {
        gather()
        walk()
        tap("Interact · Fish")
        text(sea)
        photo("shore")
        if (aurora) {
            stage = "shoal"
            land("Net +2 Lumen", 1, 2)
        } else {
            stage = "oil"
            land("Reel +1 Lumen", 1, 1)
            stage = "haul"
            land("Haul +1 Cu ore", 0, 0)
        }
    }

    private fun confirm(reopened: Boolean) {
        stage = if (reopened) "reopened" else "receipt"
        check(onShore(frame())) { "Expected dry shore at $stage" }
        if (reopened) tap("Interact · Fish")
        text(sea)
        val p = frame()
        check(onShore(p))
        check(p.moss == if (aurora) 1 else 0)
        check(p.lumen == if (aurora) 2 else 0)
        photo(stage)
        stage = "save"
        tap("Pause")
        text("Resume expedition")
        tap("Save")
        text("Saved and verified.")
        verifySlot(true)
        report("manual save verified")
        photo(if (reopened) "resaved" else "saved")
        tap("Resume expedition")
        advance(5)
    }

    fun run(reopened: Boolean) {
        val ctx = test.targetContext
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT &&
            ctx.packageName == "com.shamelessabyss.vesperwake.qa.river")
        check(seed == 122L || seed == 117L)
        check(ctx.getSharedPreferences("vesper_worlds_v1", 0).getString("active", null) == "ONE")
        folder.mkdirs()
        log.writeText("uptime_ms\ttick\tx\ty\tmoss\tlumen\tstage\tevent\n")
        test.runOnMainSync {
            val pos = IntArray(2)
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
            if (!reopened) fish()
            confirm(reopened)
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
