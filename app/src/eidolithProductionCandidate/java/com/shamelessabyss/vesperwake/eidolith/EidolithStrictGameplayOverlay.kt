// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Presentation contract only: worker owns native evidence, retry safety and gameplay input gating. */
internal class EidolithStrictGameplayState {
    enum class Phase { STARTING, RUNNING, BLOCKED }
    enum class Backend(val display: String) {
        DIRECT_VULKAN("Direct Vulkan"), ANGLE_ON_VULKAN("ANGLE on Vulkan"),
    }
    enum class Failure(val explanation: String) {
        VULKAN_UNAVAILABLE("This device or build did not supply the required Vulkan renderer."),
        INITIALIZATION_FAILED("EIDOLITH could not start the Vulkan renderer."),
        TARGET_LOST("The Vulkan display changed or became unavailable."),
        FRAME_UNVERIFIED("EIDOLITH could not verify a current frame on this display."),
        NATIVE_FAILURE("The native renderer stopped or reported an error."),
        PROOF_TIMED_OUT("The required Vulkan frame was not verified in time."),
    }
    data class Update(
        val generation: Long,
        val event: Long,
        val phase: Phase,
        val backend: Backend? = null,
        val failure: Failure? = null,
        val retrySafe: Boolean = false,
    ) {
        init {
            require(generation > 0L && event > 0L)
            require((phase == Phase.BLOCKED) == (failure != null))
            require(phase == Phase.BLOCKED || !retrySafe)
            require((phase != Phase.BLOCKED) == (backend != null))
        }
    }
    data class Retry(val generation: Long, val event: Long)

    var current: Update? = null
        private set
    private var retrySent = false

    /** RUNNING is only representable after STARTING on the exact generation. */
    fun accept(next: Update): Boolean {
        val previous = current
        if (previous == null || next.generation > previous.generation) {
            if (next.phase == Phase.RUNNING) return false
            retrySent = false
        } else {
            if (next.generation < previous.generation || next.event <= previous.event) return false
            val valid = when(previous.phase) {
                Phase.STARTING -> true
                Phase.RUNNING -> next.phase != Phase.STARTING
                Phase.BLOCKED -> next.phase == Phase.BLOCKED
            }
            if (!valid || (next.phase != Phase.BLOCKED && previous.backend != next.backend)) return false
        }
        current = next
        return true
    }

    val canRetry get() = current?.retrySafe == true && !retrySent
    fun requestRetry(): Retry? {
        val active = current ?: return null
        if (!canRetry) return null
        retrySent = true
        return Retry(active.generation,active.event)
    }
}

/**
 * Opaque startup/error UI over a separately owned GPU TextureView. Never touches renderer
 * resources and never draws gameplay. Only a noninteractive backend badge is shown in RUNNING.
 *
 * Add last among game siblings. For full input isolation the owner must also gate game, controller
 * and accessibility actions outside this view. Rendering updates must come from the owner on UI.
 */
internal class EidolithStrictGameplayOverlay(
    context: Context,
    private val onRetry: (EidolithStrictGameplayState.Retry) -> Unit,
) : FrameLayout(context) {
    private val model = EidolithStrictGameplayState()
    private val coverColor = Color.rgb(18,12,28)
    private val screen: ScrollView
    private val badge = TextView(context).apply {
        textSize = 12f
        setTextColor(Color.rgb(246,237,255))
        isClickable = false
        isFocusable = false
        setPadding(dp(9),dp(4),dp(9),dp(4))
        background = GradientDrawable().apply { setColor(Color.argb(215,18,12,28)); cornerRadius = dp(10).toFloat() }
        visibility = View.GONE
    }
    private val headline = TextView(context).apply {
        text = "Starting EIDOLITH"
        textSize = 25f
        setTextColor(Color.rgb(246,237,255))
    }
    private val detail = TextView(context).apply {
        text = "Waiting for a verified Vulkan frame."
        textSize = 17f
        setTextColor(Color.rgb(214,192,235))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val retry = Button(context).apply {
        text = "Retry Vulkan"
        isAllCaps = false
        visibility = View.GONE
        setOnClickListener {
            checkUi()
            val request = model.requestRetry() ?: return@setOnClickListener
            isEnabled = false
            detail.text = "Retry requested. Waiting for the renderer."
            onRetry(request)
        }
    }

    init {
        checkUi()
        setBackgroundColor(coverColor)
        // With no current update we start opaque and touch-modal, not with an apparent game.
        isClickable = true
        isFocusable = false
        isSaveEnabled = false
        val inset = dp(24)
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(inset,inset,inset,inset)
            addView(headline, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(detail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(retry, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        screen = ScrollView(context).apply {
            isFillViewport = true
            addView(body, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        addView(screen, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT,Gravity.CENTER))
        addView(badge, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.END or Gravity.BOTTOM).apply { marginEnd = dp(8); bottomMargin = dp(8) })
    }

    /** True iff the now-visible state was accepted; stale updates never disclose the old surface. */
    fun render(update: EidolithStrictGameplayState.Update): Boolean {
        checkUi()
        val before = model.current
        if (!model.accept(update)) return false
        val changed = before == null || before.phase != update.phase || before.failure != update.failure ||
            before.retrySafe != update.retrySafe || before.generation != update.generation || before.backend != update.backend
        if (update.phase == EidolithStrictGameplayState.Phase.RUNNING) {
            if (changed) {
                screen.clearFocus()
                screen.visibility = View.GONE
                isClickable = false
                background = null
                badge.text = checkNotNull(update.backend).display
                badge.visibility = View.VISIBLE
            }
        } else {
            if (changed) {
                // Both backends break proof on generation changes. Never let an old frame show through.
                badge.visibility = View.GONE
                setBackgroundColor(coverColor)
                isClickable = true
                screen.visibility = View.VISIBLE
                val angle = update.backend == EidolithStrictGameplayState.Backend.ANGLE_ON_VULKAN
                headline.text = when {
                    update.phase == EidolithStrictGameplayState.Phase.BLOCKED -> "Vulkan gameplay unavailable"
                    angle -> "Trying ANGLE on Vulkan"
                    else -> "Starting EIDOLITH"
                }
                detail.text = update.failure?.let { "${it.explanation} No GPU backend was verified." } ?:
                    (if (angle) "Waiting for a verified ANGLE-on-Vulkan frame." else "Waiting for a verified direct Vulkan frame.")
            }
            retry.visibility = if (update.retrySafe) View.VISIBLE else View.GONE
            retry.isEnabled = model.canRetry
        }
        return true
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    private fun checkUi() {
        check(Looper.myLooper() === Looper.getMainLooper()) { "Strict gameplay overlay is UI-thread only" }
    }
}
