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
    private var render: ((Int, Int, Surface) -> ByteArray)? = null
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

    data class Observation(val pane: Int, val step: Int, val coldTransactionNanos: Long)

    /** Call once on main; renderer runs serially off main, reply runs on main. */
    fun begin(draw: (Int, Int, Surface) -> ByteArray, completed: (Result<List<Observation>>) -> Unit) {
        check(Looper.myLooper() === Looper.getMainLooper() && !closed && render == null)
        render = draw
        done = completed
        for (pane in panes) pane.view.surfaceTexture?.let { pane.start(it) }
    }

    private fun finishFixture(result: Result<List<Observation>>) {
        val callback = done ?: return
        done = null
        callback(result)
    }

    override fun onDestroy() {
        closed = true
        worker.shutdown()
        finishFixture(Result.failure(IllegalStateException("Fixture Activity destroyed")))
        super.onDestroy()
    }

    private class Lease(val surfaceTexture: SurfaceTexture) {
        var releaseAfterNative = false // Main-thread only.
    }

    private inner class Pane(private val index: Int) : TextureView.SurfaceTextureListener {
        val view = TextureView(this@EidolithStrataFixtureActivity).apply { surfaceTextureListener = this@Pane }
        val observations = mutableListOf<Observation>()
        private val frameCount = if (index == 0) 1 else 5
        private var lease: Lease? = null
        private var updates = 0
        private var submissionEpoch = 0
        private var startedAt = 0L
        private var pixels: ByteArray? = null

        fun complete() = observations.size == frameCount

        fun start(texture: SurfaceTexture) {
            val draw = render ?: return
            if (complete() || lease != null || pixels != null || closed || done == null || !view.isAvailable) return
            val step = observations.size
            submissionEpoch = updates
            startedAt = SystemClock.elapsedRealtimeNanos()
            val active = Lease(texture)
            lease = active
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
                    lease = null
                    if (active.releaseAfterNative) active.surfaceTexture.release()
                    if (!closed && !active.releaseAfterNative && view.surfaceTexture === texture) {
                        frame.fold(
                            onSuccess = { rgba -> pixels = rgba; sample() },
                            onFailure = { error -> finishFixture(Result.failure(error)) },
                        )
                    }
                }
            }
        }

        private fun sample() {
            val raw = pixels ?: return
            if (closed || done == null || updates == submissionEpoch || !view.isAvailable) return
            val bitmap = view.getBitmap(64, 64) ?: return
            try {
                if (matches(bitmap, raw)) {
                    observations += Observation(index, observations.size, SystemClock.elapsedRealtimeNanos() - startedAt)
                    pixels = null
                    if (panes.all { it.complete() }) {
                        finishFixture(Result.success(panes.flatMap { it.observations }))
                    } else {
                        // Submit again only after Android has consumed the previous image.
                        view.surfaceTexture?.let(::start)
                    }
                }
            } finally {
                bitmap.recycle()
            }
        }

        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = start(texture)
        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
            if (view.surfaceTexture !== texture) return
            ++updates
            sample()
        }
        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
            val active = lease?.takeIf { it.surfaceTexture === texture }
            if (active != null) active.releaseAfterNative = true
            finishFixture(Result.failure(IllegalStateException("Fixture surface $index retired")))
            return active == null // JNI owns the lease until native cleanup returns.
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
