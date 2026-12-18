// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import android.widget.LinearLayout
import java.util.concurrent.Executors
import kotlin.math.abs

/** Debug-only disposable surfaces; never constructs a game, world, or audio session. */
class EidolithStrataFixtureActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { job ->
        Thread(job, "eidolith-strata-fixture").apply { isDaemon = true }
    }
    private lateinit var panes: List<Pane>
    private var render: ((Int, Int, Surface) -> ByteArray?)? = null
    private var observationOnly = false
    private var observationFrameCount = 5
    private var close: ((Int) -> Unit)? = null
    private var done: ((Result<List<Observation>>) -> Unit)? = null
    private var closed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        panes = List(2) { Pane(it) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            for (pane in panes) addView(pane.view, LinearLayout.LayoutParams(128, 128))
        })
    }

    /** Structural evidence of a specific TextureView retiring, independent of log wording. */
    class SurfaceRetired(val pane: Int, detail: String) :
        IllegalStateException("Fixture surface $pane retired; $detail")

    data class Observation(val pane: Int, val step: Int, val verificationTransactionNanos: Long,
                           val textureUpdatedNanos: Long? = null)

    /** Call once on main; renderer runs serially off main, reply runs on main. */
    fun begin(draw: (Int, Int, Surface) -> ByteArray, dispose: (Int) -> Unit,
              completed: (Result<List<Observation>>) -> Unit) =
        beginInternal(draw, dispose, completed)

    fun beginObservationOnly(draw: (Int, Int, Surface) -> Unit, dispose: (Int) -> Unit,
                             completed: (Result<List<Observation>>) -> Unit) =
        beginObservationSeries(5, draw, dispose, completed=completed)

    private var lastObservation: (() -> Unit)?=null

    fun beginObservationSeries(count: Int, draw: (Int, Int, Surface) -> Unit,
                               dispose: (Int) -> Unit, onLastObservation: (() -> Unit)?=null,
                               completed: (Result<List<Observation>>) -> Unit) {
        check(render == null)
        require(count in 1..64)
        observationOnly = true
        observationFrameCount = count
        lastObservation=onLastObservation
        // This is a visible disposable test window, not a background producer.
        panes[1].view.keepScreenOn = true
        beginInternal({ pane, step, surface -> draw(pane, step, surface); null }, dispose, completed)
    }

    private fun beginInternal(draw: (Int, Int, Surface) -> ByteArray?, dispose: (Int) -> Unit,
                              completed: (Result<List<Observation>>) -> Unit) {
        check(Looper.myLooper() === Looper.getMainLooper() && !closed && render == null)
        render = draw
        close = dispose
        done = completed
        for (pane in participatingPanes()) pane.view.surfaceTexture?.let { pane.start(it) }
    }

    private fun finishFixture(result: Result<List<Observation>>) {
        val callback = done ?: return
        done = null
        lastObservation=null
        if (result.isFailure) panes.forEach { it.retire() }
        callback(result)
    }

    private fun participatingPanes() = if (observationOnly) panes.subList(1, 2) else panes

    private fun finishIfComplete() {
        val active = participatingPanes()
        if (active.all { it.complete() && !it.ownsTexture() }) {
            finishFixture(Result.success(active.flatMap { it.observations }))
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && observationOnly && ::panes.isInitialized && !closed) panes[1].resumeObservation()
    }

    /** Main-thread snapshot for a host timeout; never itself supplies evidence. */
    fun describeObservationProgress(): String {
        check(Looper.myLooper() === Looper.getMainLooper())
        return panes[1].describe()
    }

    /** Retire without accepting any further callbacks; used by the bounded lab trace. */
    fun abortObservationSeries(): List<Observation> {
        check(Looper.myLooper() === Looper.getMainLooper() && observationOnly)
        val accepted = panes[1].observations.toList()
        finishFixture(Result.failure(IllegalStateException("Observation series aborted")))
        return accepted
    }

    override fun onDestroy() {
        closed = true
        panes.forEach { it.retire() }
        worker.shutdown()
        finishFixture(Result.failure(IllegalStateException("Fixture Activity destroyed")))
        super.onDestroy()
    }

    private class Lease(val surfaceTexture: SurfaceTexture) {
        // Main-thread only; closing itself is enqueued on the native worker.
        var releaseAfterNative = false
        var retiring = false
        var drawing = false
    }

    private inner class Pane(private val index: Int) : TextureView.SurfaceTextureListener {
        val view = TextureView(this@EidolithStrataFixtureActivity).apply { surfaceTextureListener = this@Pane }
        val observations = mutableListOf<Observation>()
        private val frameCount get() = if (index == 0) 1 else if (observationOnly) observationFrameCount else 5
        private var lease: Lease? = null
        private var updates = 0
        private var submissionEpoch = 0
        private var startedAt = 0L
        private var pixels: ByteArray? = null
        private var renderReady = false
        private var previousTextureTimestamp = 0L
        private var lastCallbackTimestamp = 0L
        private var freshBufferEpoch = -1
        private var freshBufferObservedAt = 0L
        private var redrawGeneration = 0
        private var redrawRequests = 0

        private fun visibleObservationSurface(): Boolean =
            hasWindowFocus() && view.isAttachedToWindow && view.isShown &&
                view.isHardwareAccelerated && view.isAvailable

        fun describe() =
            "pane=$index step=${observations.size}/$frameCount focus=${hasWindowFocus()} " +
                "attached=${view.isAttachedToWindow} shown=${view.isShown} hw=${view.isHardwareAccelerated} " +
                "available=${view.isAvailable} lease=${lease != null} nativeDrawing=${lease?.drawing} " +
                "nativeReady=$renderReady callbacks=$updates sinceArm=${updates - submissionEpoch} " +
                "baselineTextureNs=$previousTextureTimestamp lastCallbackTextureNs=$lastCallbackTimestamp " +
                "currentTextureNs=${view.surfaceTexture?.timestamp} " +
                "freshBufferEpoch=$freshBufferEpoch redrawRequests=$redrawRequests"

        fun resumeObservation() {
            val texture = view.surfaceTexture ?: return
            sample()
            if (renderReady) requestObservationRedraw(texture)
            else start(texture)
        }

        fun complete() = observations.size == frameCount
        fun ownsTexture() = lease != null

        fun retire() {
            val active = lease ?: return
            if (active.retiring) return
            active.retiring = true
            ++redrawGeneration
            val dispose = close
            worker.execute {
                val outcome = runCatching { dispose?.invoke(index) }
                main.post {
                    check(lease === active)
                    lease = null
                    if (active.releaseAfterNative) active.surfaceTexture.release()
                    outcome.exceptionOrNull()?.let { finishFixture(Result.failure(it)) }
                    if (!closed) finishIfComplete()
                }
            }
        }

        fun start(texture: SurfaceTexture) {
            val draw = render ?: return
            if ((observationOnly && (index != 1 || !visibleObservationSurface())) || complete() || renderReady || closed || done == null || !view.isAvailable) return
            val active = lease ?: Lease(texture).also { lease = it }
            if (active.retiring || active.drawing || active.surfaceTexture !== texture) return
            active.drawing = true
            val step = observations.size
            submissionEpoch = updates
            previousTextureTimestamp = if (observationOnly) texture.timestamp else 0L
            freshBufferEpoch = -1
            freshBufferObservedAt = 0L
            redrawRequests = 0
            ++redrawGeneration
            startedAt = SystemClock.elapsedRealtimeNanos()
            worker.execute {
                val frame = runCatching {
                    val surface = Surface(texture)
                    try {
                        draw(index, step, surface)
                    } finally {
                        surface.release()
                    }
                }
                main.post {
                    active.drawing = false
                    if (!closed && !active.retiring && view.surfaceTexture === texture) {
                        frame.fold(
                            onSuccess = { rgba ->
                                pixels = rgba
                                renderReady = true
                                sample()
                                if (observationOnly && renderReady) requestObservationRedraw(texture)
                            },
                            onFailure = { error -> finishFixture(Result.failure(error)) },
                        )
                    }
                }
            }
        }

        private fun sample() {
            if (closed || done == null || !renderReady || updates == submissionEpoch || !view.isAvailable) return
            if (observationOnly) {
                val active = lease ?: return
                if (active.retiring || view.surfaceTexture !== active.surfaceTexture ||
                    !visibleObservationSurface() || updates <= submissionEpoch) return
                // The callback can precede the RenderThread latch. Reobserve
                // the actual token after the callback without a pixel readback.
                if (freshBufferEpoch <= submissionEpoch) {
                    val token = active.surfaceTexture.timestamp
                    if (token <= 0L || token == previousTextureTimestamp) return
                    freshBufferEpoch = updates
                    freshBufferObservedAt = SystemClock.elapsedRealtimeNanos()
                }
                acceptObservation()
                return
            }
            val raw = checkNotNull(pixels)
            val bitmap = view.getBitmap(64, 64) ?: return
            try {
                if (matches(bitmap, raw)) acceptObservation()
            } finally {
                bitmap.recycle()
            }
        }

        private fun requestObservationRedraw(texture: SurfaceTexture) {
            val generation = ++redrawGeneration
            fun kick(remaining: Int) {
                if (closed || done == null || !renderReady || !visibleObservationSurface() ||
                    view.surfaceTexture !== texture || generation != redrawGeneration) return
                sample()
                if (generation != redrawGeneration || !renderReady || remaining == 0 || redrawRequests >= 8) return
                ++redrawRequests
                view.postInvalidateOnAnimation()
                // Bounded UI opportunities only. Never manufacture a buffer or
                // count lack of change as a frame.
                main.postDelayed({ kick(remaining - 1) }, 40L)
            }
            kick(8)
        }

        private fun acceptObservation() {
            ++redrawGeneration
            observations += Observation(index, observations.size, SystemClock.elapsedRealtimeNanos() - startedAt,
                if (observationOnly) freshBufferObservedAt else null)
            pixels = null
            renderReady = false
            if (complete()) {
                val marker=lastObservation
                lastObservation=null
                if(marker!=null) {
                    try { marker() } catch (error:Throwable) {
                        finishFixture(Result.failure(error))
                        return
                    }
                }
                retire()
            } else {
                // One in-flight buffer per surface, next only after its predecessor is observed.
                view.surfaceTexture?.let(::start)
            }
        }

        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = start(texture)
        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
            if (view.surfaceTexture !== texture) return
            ++updates
            if (observationOnly) {
                lastCallbackTimestamp = texture.timestamp
                val active = lease
                if (active != null && !active.retiring && (active.drawing || renderReady) &&
                    updates > submissionEpoch && lastCallbackTimestamp > 0L &&
                    lastCallbackTimestamp != previousTextureTimestamp) {
                    if (freshBufferEpoch <= submissionEpoch) {
                        freshBufferEpoch = updates
                        freshBufferObservedAt = SystemClock.elapsedRealtimeNanos()
                    }
                }
            }
            sample()
        }
        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
            val active = lease?.takeIf { it.surfaceTexture === texture }
            if (active != null) {
                active.releaseAfterNative = true
                retire()
            }
            if ((!observationOnly || (index == 1 && active != null)) && !complete()) {
                finishFixture(Result.failure(SurfaceRetired(index, describe())))
            }
            return active == null // The worker releases only after retiring native resources.
        }
    }

    private fun matches(texture: Bitmap, rgba: ByteArray): Boolean {
        if (texture.width != 64 || texture.height != 64 || rgba.size != 4096) return false
        fun within(x: Int, y: Int): Boolean {
            val at = 4 * (y * 32 + x)
            val color = texture.getPixel(2 * x + 1, 2 * y + 1)
            return abs(Color.red(color) - (rgba[at].toInt() and 255)) <= 10 &&
                abs(Color.green(color) - (rgba[at + 1].toInt() and 255)) <= 10 &&
                abs(Color.blue(color) - (rgba[at + 2].toInt() and 255)) <= 10
        }
        for (y in intArrayOf(3, 12, 20, 28)) for (x in intArrayOf(3, 12, 20, 28)) if (!within(x, y)) return false
        return within(28, 10) // Specific crystal tip, visible only in the revealed case.
    }
}
