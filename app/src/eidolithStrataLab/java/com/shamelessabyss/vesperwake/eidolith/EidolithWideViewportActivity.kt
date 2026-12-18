// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.widget.LinearLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.abs

/** Disposable Android surfaces for the wide compute proof only. */
class EidolithWideViewportActivity : Activity() {
    data class Fixture(val packet: ByteArray, val expected: ByteArray)
    private val worker = Executors.newSingleThreadExecutor { run -> Thread(run, "eidolith-wide-wsi") }
    private val ui = Handler(Looper.getMainLooper())
    private var reply: ((Result<List<String>>) -> Unit)? = null
    private val panes = mutableListOf<Pane>()
    private var closed = false

    fun begin(
        shader: ByteArray, fixtures: List<Fixture>, done: (Result<List<String>>) -> Unit,
    ) {
        check(!closed && reply == null && panes.isEmpty() && fixtures.size == 2)
        check(Looper.myLooper() === Looper.getMainLooper())
        require(shader.size in 20..65536)
        reply = done
        try {
            fixtures.forEachIndexed { index, frame -> panes += Pane(shader, frame, index) }
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.BLACK)
            }
            for (pane in panes) {
                container.addView(pane.view, LinearLayout.LayoutParams(pane.width, pane.height))
            }
            setContentView(container)
        } catch (failure: Exception) {
            finishProof(Result.failure(failure))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.setBackgroundColor(Color.BLACK)
    }

    override fun onDestroy() {
        closed = true
        worker.shutdown()
        finishProof(Result.failure(IllegalStateException("Wide fixture closed before verification")))
        super.onDestroy()
    }

    private fun finishProof(result: Result<List<String>>) {
        val callback = reply ?: return
        reply = null
        callback(result)
    }

    private class Lease(val texture: SurfaceTexture) {
        var release = false // Main-thread only.
    }

    private inner class Pane(private val shader: ByteArray, private val fixture: Fixture, private val index: Int) :
        TextureView.SurfaceTextureListener {
        val width: Int
        val height: Int
        val view = TextureView(this@EidolithWideViewportActivity)
        private var active: Lease? = null
        private var observedSurface = false
        private var proofDigest: String? = null
        private var submitted = false
        var digest: String? = null
            private set

        init {
            require(fixture.packet.size in 28..68 * 1024)
            val data = ByteBuffer.wrap(fixture.packet).order(ByteOrder.LITTLE_ENDIAN)
            width = data.getInt(0)
            height = data.getInt(4)
            require(width in 1..192 && height in 1..128 && fixture.expected.size == width * height * 4)
            view.isOpaque = true
            view.surfaceTextureListener = this
        }

        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, nativeWidth: Int, nativeHeight: Int) {
            if (closed || reply == null || submitted) return
            submitted = true
            if (nativeWidth != width || nativeHeight != height) {
                finishProof(Result.failure(IllegalStateException("Wide pane $index layout: ${nativeWidth}×$nativeHeight")))
                return
            }
            texture.setDefaultBufferSize(width, height)
            val lease = Lease(texture)
            active = lease
            worker.execute {
                val result = runCatching {
                    val proof = ByteArray(fixture.expected.size) { 0xa5.toByte() }
                    val surface = Surface(texture)
                    try {
                        System.loadLibrary("vesper_wsi")
                        val outcome = nativePresentWide(surface, shader, fixture.packet, proof)
                        check(outcome == "Wide viewport queued") { "Wide pane $index: $outcome" }
                    } finally {
                        surface.release()
                    }
                    check(proof.contentEquals(fixture.expected)) { "Wide pane $index GPU RGBA8 differs from scalar reference" }
                    MessageDigest.getInstance("SHA-256").digest(proof)
                        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
                }
                ui.post {
                    active = null
                    if (lease.release) lease.texture.release()
                    if (closed || lease.release || view.surfaceTexture !== texture) return@post
                    result.fold(
                        onSuccess = { proofDigest = it; samplePixels() },
                        onFailure = { finishProof(Result.failure(it)) },
                    )
                }
            }
        }

        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
            if (view.surfaceTexture !== texture) return
            observedSurface = true
            samplePixels()
        }

        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) {
            if (!closed && (w != width || h != height)) {
                finishProof(Result.failure(IllegalStateException("Wide pane $index resized during proof")))
            }
        }

        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
            val lease = active?.takeIf { it.texture === texture }
            if (lease != null) lease.release = true
            if (!closed && digest == null) {
                finishProof(Result.failure(IllegalStateException("Wide pane $index retired before observation")))
            }
            return lease == null
        }

        private fun samplePixels() {
            val matchesReadback = proofDigest ?: return
            if (closed || reply == null || digest != null || !observedSurface || !view.isAvailable) return
            val bitmap = view.getBitmap(width, height) ?: return
            try {
                val screen = IntArray(width * height)
                bitmap.getPixels(screen, 0, width, 0, 0, width, height)
                val rgba = fixture.expected
                val matches = screen.indices.all { at ->
                    val texel = screen[at]
                    abs(Color.red(texel) - (rgba[at*4].toInt() and 255)) <= 10 &&
                        abs(Color.green(texel) - (rgba[at*4+1].toInt() and 255)) <= 10 &&
                        abs(Color.blue(texel) - (rgba[at*4+2].toInt() and 255)) <= 10
                }
                if (!matches) return
                digest = matchesReadback
                val all = panes.mapNotNull { it.digest }
                if (all.size == panes.size) finishProof(Result.success(all))
            } finally {
                bitmap.recycle()
            }
        }
    }

    private companion object {
        @JvmStatic
        private external fun nativePresentWide(surface: Surface, shader: ByteArray, packet: ByteArray, proof: ByteArray): String
    }
}
