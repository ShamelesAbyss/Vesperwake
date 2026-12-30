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
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.sign

/** Lantern Supper. Android QA only. Uses rendered poses and Android labels
 * for observation. Every gameplay input is a touchscreen event. */
internal class NightFishing(
    private val test: Instrumentation,
    private val field: View,
    private val floor: View
) {
    private val ui = test.uiAutomation
    private val pose = AtomicReference<DrawnPrisma>()
    private val area = Rect()
    private var radius = 0f
    private val folder = File(test.targetContext.filesDir, "journey")
    private val stamp = "fish-" + System.currentTimeMillis()
    private val log = File(folder, "$stamp.tsv")
    private var stage = "boot"
    private fun now() = SystemClock.uptimeMillis()
    private fun frame() = checkNotNull(pose.get())
    private fun report(message: String) {
        val p = pose.get()
        val row = "${now()}\t${p?.tick}\t${p?.x}\t${p?.y}\t${p?.moss}\t${p?.lumen}\t$stage\t$message"
        android.util.Log.i("NightFishing", row)
        log.appendText(row + "\n")
    }
    // The submitted pose and accessibility nodes can lead SurfaceFlinger.
    // Retain the first matching composited image, without sleeping a guessed
    // number of ticks or recapturing a different frame for the artifact.
    private fun floatPhoto(bite: Boolean): Bitmap {
        var kept: Bitmap? = null
        until(if (bite) "the amber bite on screen" else "the cast float on screen") {
            val p = frame()
            if (!p.grounded || p.nativeSeed != 12L || p.moss != 2 ||
                p.heroSlot !in (if (bite) 192..195 else 184..195)) return@until false
            val raw = ui.takeScreenshot() ?: return@until false
            val image = if (raw.config == Bitmap.Config.HARDWARE) {
                try { raw.copy(Bitmap.Config.ARGB_8888, false) } finally { raw.recycle() }
            } else raw
            image ?: return@until false
            try {
                val w = image.width / 3
                val h = image.height / 5
                val pixels = IntArray(w * h)
                image.getPixels(pixels, 0, w, image.width / 2, 2 * h, w, h)
                if (RodWitness.visible(pixels, w, h, bite)) kept = image
                kept != null
            } finally {
                if (kept == null) image.recycle()
            }
        }
        return checkNotNull(kept)
    }

    private fun photo(name: String) {
        val image = when(name) {
            "cast", "bite-oil" -> floatPhoto(name == "bite-oil")
            else -> checkNotNull(ui.takeScreenshot())
        }
        keep(name, image)
    }

    private fun keep(name: String, image: Bitmap) {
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
        error("Timed out on $what at $stage, Hero slot ${pose.get()?.heroSlot} at tick ${pose.get()?.tick}")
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
            // A Grove button can move after an earlier material is taken.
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
    private val menus = BankJourney(test, ::finger, ::report)
    private fun profession(name: String) {
        menus.open(name)
        advance(7)
        prompt("Trail")
    }
    private fun tap(name: String) {
        val hit = prompt(name).rect
        report("tap $name $hit")
        finger(MotionEvent.ACTION_DOWN, hit.exactCenterX(), hit.exactCenterY())
        finger(MotionEvent.ACTION_UP)
        if (stage != "save") advance(7)
    }

    private fun bank() {
        walkTo(-327.55)
        check(frame().x in -327.9..-327.15 && frame().grounded)
    }

    private fun walkTo(target: Double) {
        val x = area.left + .1932f * area.width()
        val y = area.top + .85f * area.height()
        repeat(5) {
            if (abs(frame().x - target) <= .25 && frame().grounded) return
            var previous = 0f
            finger(MotionEvent.ACTION_DOWN, x, y)
            try {
                until("bank walk to $target", 20000) {
                    val distance = target - frame().x
                    val strength = when {
                        abs(distance) > 1.8 -> 1f
                        abs(distance) > .8 -> .48f
                        else -> .31f
                    } * distance.sign.toFloat()
                    if (strength != previous) {
                        finger(MotionEvent.ACTION_MOVE, x + radius * strength, y)
                        previous = strength
                    }
                    abs(distance) <= .15
                }
            } finally { finger(MotionEvent.ACTION_UP) }
            advance(10)
            report("stick released")
        }
        check(frame().grounded && abs(frame().x - target) <= .4)
    }

    private fun grow() {
        stage = "grove"
        check(frame().moss == 0 && frame().lumen == 0 && abs(frame().x + 340.5) < .15)
        profession("Grove")
        for (part in listOf("Branch", "Bark cord", "Flake", "Make axe")) tap(part)
        text("Moon fir")
        repeat(3) {
            tap("Chop")
            advance(14)
        }
        tap("Take logs")
        tap("Plant")
        text("Sapling")
        photo("sapling")
        stage = "growth"
        val start = frame().tick
        until("the fir to grow back", 175000) {
            if (frame().tick < start + 2850) {
                SystemClock.sleep(250)
                false
            } else {
                // The Grove ribbon has an 18 s idle limit. Growing a tree
                // takes longer, so return by the same route as the player.
                if (find(true) { it == "Trail" } == null) profession("Grove")
                find(true) { it == "Prune +2 moss" } != null
            }
        }
        text("Prune for moss")
        photo("mature")
        tap("Prune +2 moss")
        until("two moss") { frame().moss == 2 }
        text("Sapling")
        photo("pruned")
    }

    private fun fish() {
        stage = "walk"
        tap("Trail")
        bank()
        prompt("Interact · Fish")
        profession("Fish")
        text("Fishing bank")
        photo("bank")
        for ((index, action) in listOf("Reel +1 Lumen", "Cook +125C = 125").withIndex()) {
            stage = if (index == 0) "oil" else "supper"
            tap("Cast line")
            if (index == 0) {
                check(android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    "The moving-rod journey requires Android animators"
                }
                until("a live rod after casting") { frame().heroSlot in 184..195 }
                report("rod after casting slot="+frame().heroSlot)
                photo("cast")
            }
            prompt("Reel +1 Lumen")
            check(frame().moss == 2 - index)
            if (index == 0) {
                // Require two distinct live pulls after the bite. Neither the
                // cast receipt nor a static idle frame proves that the armed
                // Hero has handed control to the rod.
                var first:DrawnPrisma?=null
                var next:DrawnPrisma?=null
                until("two different rod poses while the float is down") {
                    val p=frame()
                    if(!p.grounded || p.nativeSeed!=12L || p.moss!=2 ||
                        p.heroSlot !in 192..195)return@until false
                    val a=first
                    if(a==null)first=p
                    else if(p.tick>a.tick && p.heroSlot!=a.heroSlot && p.x==a.x)next=p
                    next!=null
                }
                report("TIDEHAND_DRAW_PASS seed=12 first="+checkNotNull(first).heroSlot+
                    " next="+checkNotNull(next).heroSlot)
                photo("bite-$stage")
                tap(action)
            } else {
                menus.sellSupper(::photo)
                advance(7)
                // Closing Market can leave Fish open. Until the dialog has
                // actually relinquished focus, neither field node exists.
                // A single empty accessibility read cannot select a route.
                var resume: Label? = null
                until("fishing controls after Market") {
                    resume = find(true) { it == "Trail" || it == "Interact · Fish" }
                    resume != null
                }
                if (checkNotNull(resume).name == "Interact · Fish") tap("Interact · Fish")
                prompt("Trail")
                text("1B  25C")
            }
            until("accepted $action") { frame().moss == 1 - index && frame().lumen == 1 }
            until("stow rod after taking the catch") { frame().heroSlot !in 184..195 }
            report("accepted $action")
            text("Fishing bank")
            advance(9)
            photo("caught-$stage")
        }
    }
    private fun receipt(reopened: Boolean) {
        stage = if (reopened) "reopened" else "receipt"
        check(frame().x in -328.0..-327.0 && frame().moss == 0 && frame().lumen == 1)
        if (reopened) tap("Interact · Fish")
        text("Fishing bank")
        text("1B  25C")
        text("125 copper  /  Bring 1 moss for bait")
        photo("$stage-coins")
        profession("Grove")
        text("Wood 10")
        photo("$stage-timber")
    }
    private fun save() {
        stage = "save"
        tap("Pause")
        text("Resume expedition")
        tap("Save")
        text("Saved and verified.")
        report("manual save verified")
        photo("saved")
        tap("Resume expedition")
        advance(5)
    }

    // Independent of the simulation's bite bit. Inspect only the fishing post
    // projected through the same camera that the touchscreen uses.
    private fun pennant(raised: Boolean): Bitmap {
        var captured: Bitmap? = null
        until("Sedge pennant raised=$raised", 20000) {
            val p = frame()
            if (!p.grounded || p.nativeSeed != 54L || abs(p.x - 42.5) > .43 ||
                abs(p.y + .72 - 6) > .08 || p.moss != 1 || p.lumen != 0) return@until false
            val box = Rect()
            test.runOnMainSync {
                val a = field.tag as DoubleArray
                val unit = a[0]
                val origin = IntArray(2)
                field.getLocationOnScreen(origin)
                val x = origin[0] + field.width * .5 + (46.5 - p.x - a[1]) * unit
                val y = origin[1] + field.height * .5 + (6 - p.y - a[2]) * unit
                box.set((x - unit).toInt(), (y - 2.5 * unit).toInt(),
                    (x + unit).toInt(), (y - .85 * unit).toInt())
            }
            val raw = ui.takeScreenshot() ?: return@until false
            val image = if (raw.config == Bitmap.Config.HARDWARE) {
                try { raw.copy(Bitmap.Config.ARGB_8888, false) } finally { raw.recycle() }
            } else raw
            image ?: return@until false
            try {
                check(!box.isEmpty && Rect(0, 0, image.width, image.height).contains(box))
                val w = box.width()
                val h = box.height()
                val pixels = IntArray(w * h)
                image.getPixels(pixels, 0, w, box.left, box.top, w, h)
                if (BankwatchWitness.visible(pixels, w, h) == raised) {
                    report("flag=$raised rect=$box")
                    captured = image
                }
                captured != null
            } finally { if (captured == null) image.recycle() }
        }
        return checkNotNull(captured)
    }

    // Observe the entire bite on the presentation thread. A single late
    // screenshot could miss a duplicate popup or outlive the catch caption.
    private class BankHud {
        val drawn = AtomicReference<DrawnFieldNotice>()
        var flag = -1L
        var paid = -1L
        var lesson = false
        var duplicate = false
        var recorded = false

        fun present(tick: Long, stage: Int, caption: String?, glyphs: Int, popup: FieldLabel?) {
            if (stage == 2 && caption != null) {
                if (flag < 0) flag = tick
                if (caption == "Aim at a block and hold Use" ||
                    caption == "Mossbound pick · Hold Use to mine") lesson = true
            }
            if (caption == "Reeled in   /   +1 Lumen" && glyphs == 16 && paid < 0) paid = tick
            if (popup?.item == FieldItem.LUMEN && popup.count > 0) duplicate = true
        }
    }

    // The guest begins with the honest cabin save. From here on every
    // gameplay command is a touch. Leave the clock running during the bite.
    fun watchBank() {
        val ctx = test.targetContext
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT &&
            ctx.packageName == "com.shamelessabyss.vesperwake.qa.river" &&
            expeditionPreferences(ctx).getString("active", null) == "TWO")
        stage = "post"
        val hud = BankHud()
        observe(hud) {
            check(frame().nativeSeed == 54L && frame().moss == 1 && frame().lumen == 0)
            advance(12)
            keep("post-idle", pennant(false))
            walkTo(46.45)
            profession("Fish")
            text("Fishing bank")
            tap("Cast line")
            until("cast at Sedge") { frame().heroSlot in 184..195 }
            report("cast at post")
            tap("Trail")
            walkTo(42.5)
            val flag = pennant(true)
            try {
                // This is the gold bearing at the cabin, not the Trail tab in Fish.
                // Confirm its action row without actually digging up the path.
                val bearing = "Trail · Bite E 4"
                tap(bearing)
                val cut = prompt("Cut down")
                check(find(true) { it == bearing || it == "Reel +1 Lumen" } == null)
                val home = frame()
                check(home.grounded && home.x >= 42 && home.x < 43 && home.moss == 1 && home.lumen == 0)
                report("full Trail ${cut.name} ${cut.rect}")
                walkTo(46.45)
                tap("Interact · Fish")
                tap("Reel +1 Lumen")
                until("paid once") {
                    val p = frame()
                    p.grounded && p.nativeSeed == 54L && p.x >= 46 && p.x < 47 &&
                        p.moss == 0 && p.lumen == 1 && p.heroSlot !in 184..195
                }
                report("caught at post")
            } finally {
                // Move the cost of PNG encoding outside the bite window.
                keep("post-flag", flag)
            }
            advance(6)
            photo("post-catch")
        }
        val painted = hud.drawn.get()?.label
        check(hud.flag >= 0 && hud.paid > hud.flag && !hud.lesson && !hud.duplicate &&
            !(painted?.item == FieldItem.LUMEN && painted.count > 0) && hud.recorded) {
            "Bank HUD flag=${hud.flag} paid=${hud.paid} lesson=${hud.lesson} popup=${hud.duplicate} " +
                "painted=${painted?.text} recorded=${hud.recorded}"
        }
        report("BANK_HUD_PASS flag=${hud.flag} catch=${hud.paid} pick=0 glyphs=16 popup=0 history=1")
    }

    fun run(reopened: Boolean) {
        val ctx = test.targetContext
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT &&
            ctx.packageName == "com.shamelessabyss.vesperwake.qa.river")
        check(ctx.getSharedPreferences("vesper_worlds_v1", 0).getString("active", null) == "ONE")
        val b = ByteBuffer.wrap(File(ctx.filesDir, "vesperwake-world-slot-1.bin").readBytes())
        check(b.int == 0x56504331 && b.getShort(6).toInt() == 4 &&
            b.getLong(24) == 12L && b.get(32).toInt() == 0)
        observe {
            check(frame().nativeSeed == 12L && frame().profile == 0)
            report("VPC1 and rendered seed=12 profile=0 terrain=4 reopened=$reopened")
            if (!reopened) {
                grow()
                fish()
            }
            receipt(reopened)
            if (!reopened) save()
            report("complete reopened=$reopened")
        }
    }

    private fun observe(bank: BankHud? = null, play: () -> Unit) {
        val ctx = test.targetContext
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
            if (bank != null) {
                val notices = (floor.parent as NightDeck).notices
                notices.drawWitness = bank.drawn
                notices.bankWitness = bank::present
            }
            field.setTag(R.id.vesper_prisma_proof, pose)
        }
        try {
            until("live grounded pose", 15000) { pose.get()?.grounded == true }
            play()
        } catch (t: Throwable) {
            report("failed $t")
            runCatching { photo("failure") }
            throw t
        } finally {
            test.runOnMainSync {
                field.setTag(R.id.vesper_prisma_proof, null)
                if (bank != null) {
                    val notices = (floor.parent as NightDeck).notices
                    notices.bankWitness = null
                    notices.drawWitness = null
                    bank.recorded = notices.history().firstOrNull() == "+1 Lumen"
                }
            }
        }
    }
}
