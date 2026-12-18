// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque

/**
 * Real Android display-size changes on an explicitly disposable emulator, not physical folding.
 * Gesture packets are delivered directly to the attached field View; this does not test InputDispatcher.
 */
internal fun verifyEidolithFoldResize(instrumentation: Instrumentation, game: MainActivity) {
    fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand(command),
    ).bufferedReader().use { it.readText().trim() }

    check(BuildConfig.DEBUG && sequenceOf("ro.kernel.qemu", "ro.boot.qemu").any {
        shell("getprop $it") == "1"
    }) { "EIDOLITH resize proof requires a disposable Android emulator" }

    // Save only strictly parsed shell-reported override values; preserve any pre-existing overrides.
    fun override(command: String, pattern: Regex): String? = shell(command).lineSequence()
        .singleOrNull { it.startsWith("Override ") }?.let {
            checkNotNull(pattern.matchEntire(it)) { "Unexpected display override: $it" }.groupValues[1]
        }
    val savedSize = override("wm size", Regex("Override size: ([0-9]{2,5}x[0-9]{2,5})"))
    check(game.resources.configuration.densityDpi == 160) {
        "Set disposable emulator density to 160 before starting the game; density changes can recreate Activity"
    }

    fun <T> ui(task: () -> T): T {
        var answer: Result<T>? = null
        instrumentation.runOnMainSync { answer = runCatching(task) }
        return checkNotNull(answer).getOrThrow()
    }
    fun <T : Any> await(why: String, task: () -> T?): T {
        val deadline = SystemClock.uptimeMillis() + 12_000L
        do {
            task()?.let { return it }
            SystemClock.sleep(60)
        } while (SystemClock.uptimeMillis() < deadline)
        error("EIDOLITH resize proof: $why")
    }
    fun findView(match: (View) -> Boolean): View? {
        val queue = ArrayDeque<View>().apply { add(game.window.decorView) }
        while (queue.isNotEmpty()) {
            val view = queue.removeFirst()
            if (view.isShown && match(view)) return view
            if (view is ViewGroup) repeat(view.childCount) { queue.add(view.getChildAt(it)) }
        }
        return null
    }
    fun field(): View = await("attached gameplay field missing") {
        ui { findView { it.contentDescription?.startsWith("Vesperwake world") == true } }
    }
    data class Sample(val width: Int, val height: Int, val tick: Double, val move: Double,
                      val aim: Double, val mine: Double, val smallDp: Int) {
        val shortPx get() = minOf(width, height)
        val neutral get() = move == 0.0 && aim == 0.0 && mine == 0.0
    }
    fun sample(view: View): Sample? = ui {
        val tag = view.tag as? DoubleArray
        if (!view.isAttachedToWindow || !view.hasWindowFocus() || !view.isShown || tag?.size != 9) null
        else Sample(view.width, view.height, tag[4], tag[6], tag[7], tag[8],
            view.resources.configuration.smallestScreenWidthDp)
    }

    fun press(view: View, downAt: Long, action: Int, x: Float, y: Float) = ui {
        val event = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try { view.dispatchTouchEvent(event) } finally { event.recycle() }
    }
    fun verifyFreshGrip(view: View, before: Sample): Long {
        val down = SystemClock.uptimeMillis()
        val x = before.width * .19f
        val y = before.height * .65f
        check(press(view, down, MotionEvent.ACTION_DOWN, x, y)) { "Fresh movement grip refused" }
        check(press(view, down, MotionEvent.ACTION_MOVE, x + before.shortPx * .13f, y))
        await("fresh grip never reached the rendered input witness") {
            sample(view)?.takeIf { it.tick > before.tick && it.move > 0.0 && it.aim == 0.0 && it.mine == 0.0 }
        }
        return down
    }

    fun diagnostics(): Pair<String, String> {
        ui {
            check(findView { it.contentDescription == "Pause" }?.performClick() == true) {
                "Pause control unavailable"
            }
        }
        fun node(match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            val root = instrumentation.uiAutomation.rootInActiveWindow ?: return null
            val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                if (current.isVisibleToUser && match(current)) return current
                repeat(current.childCount) { current.getChild(it)?.let(queue::add) }
            }
            return null
        }
        try {
            val entry = await("Field diagnostics action missing") {
                node { it.text?.toString() == "Field diagnostics" }
            }
            check(entry.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val report = await("Field diagnostics report missing") {
                node { it.text?.contains("Renderer: Android Canvas") == true }?.text?.toString()
            }
            val state = report.lineSequence().single { it.startsWith("Enabled: ") }
            check("foreground: true" in state) { "Audio lifecycle did not resume in the visible game: $state" }
            return state.substringBefore(';') to report.lineSequence().single { it.startsWith("Volumes: ") }
        } finally {
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        }
    }

    fun display(size: String) {
        shell("wm size $size")
        check(override("wm size", Regex("Override size: ([0-9]{2,5}x[0-9]{2,5})")) == size)
    }

    var attachedField: View? = null
    var downAt: Long? = null
    try {
        display("540x1200")
        val compactField = field().also { attachedField = it }
        val compact = await("compact geometry and live gameplay did not settle") {
            sample(compactField)?.takeIf { it.smallDp in 400..599 && it.shortPx in 350..570 && it.neutral }
        }
        val originalAudio = diagnostics()
        val ready = await("game did not resume after initial diagnostics") {
            sample(compactField)?.takeIf { it.tick > compact.tick && it.neutral }
        }
        downAt = verifyFreshGrip(compactField, ready)

        display("1000x820")
        val expanded = await("expanded geometry did not render a neutral frame after the held grip") {
            sample(compactField)?.takeIf { it.smallDp >= 600 && it.shortPx >= 650 && it.tick > ready.tick && it.neutral }
        }
        check(expanded.shortPx - compact.shortPx >= 150)
        check(field() === compactField) { "Display change replaced the active game view" }
        // Observe neutral before our fixture ever sends up/cancel. An old MOVE
        // delivered in the new coordinate space must not reclaim the old grip.
        val staleDown = checkNotNull(downAt)
        press(compactField, staleDown, MotionEvent.ACTION_MOVE, expanded.width * .34f, expanded.height * .65f)
        val stale = await("the resized view did not render after an old move packet") {
            sample(compactField)?.takeIf { it.tick > expanded.tick }
        }
        check(stale.neutral) { "Old movement stream rearmed after display reconfiguration: $stale" }
        press(compactField, staleDown, MotionEvent.ACTION_CANCEL, 0f, 0f)
        downAt = null
        downAt = verifyFreshGrip(compactField, stale)
        press(compactField, checkNotNull(downAt), MotionEvent.ACTION_CANCEL, 0f, 0f)
        downAt = null
        check(diagnostics() == originalAudio) { "Audio settings did not survive gameplay resize" }

        display("540x1200")
        await("compact geometry did not restore live neutral controls") {
            sample(compactField)?.takeIf {
                it.smallDp in 400..599 && kotlin.math.abs(it.shortPx - compact.shortPx) <= 3 &&
                    it.tick > expanded.tick && it.neutral
            }
        }
        check(diagnostics() == originalAudio) { "Audio settings did not survive return to compact geometry" }
    } finally {
        val held = downAt
        try {
            attachedField?.let { if (held != null) press(it, held, MotionEvent.ACTION_CANCEL, 0f, 0f) }
        } finally {
            shell("wm size ${savedSize ?: "reset"}")
        }
    }
}
