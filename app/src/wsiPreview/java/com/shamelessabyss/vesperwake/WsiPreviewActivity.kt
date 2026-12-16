package com.shamelessabyss.vesperwake

import android.app.Activity
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.TextView
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Single-frame diagnostic; the preview process never opens the game save. */
class WsiPreviewActivity : Activity(), TextureView.SurfaceTextureListener {
    private class Lease(val texture: SurfaceTexture) { var releaseByWorker = false }
    private var current: Lease? = null
    private var lastTexture: SurfaceTexture? = null
    private lateinit var label: TextView
    private var stopped = false
    private var attempted = false
    private var displayed = false
    private var summary: String? = null
    private val worker = Executors.newSingleThreadExecutor { callback ->
        Thread(callback, "vesper-wsi-preview").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    private val late = Runnable {
        if (!stopped && !isDestroyed && summary == null)
            label.text = "Driver still working. Back returns to Canvas gameplay."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        label = TextView(this).apply {
            text = "Isolated Vulkan diagnostic: waiting for a window"
            setTextColor(-1); setBackgroundColor(0xd8171026.toInt()); textSize = 18f
        }
        val texture = TextureView(this).apply { surfaceTextureListener = this@WsiPreviewActivity }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(0xff11111b.toInt())
            addView(texture, FrameLayout.LayoutParams(-1,-1))
            addView(label, FrameLayout.LayoutParams(-1,-2,android.view.Gravity.BOTTOM))
        })
    }

    override fun onStart() { super.onStart(); stopped = false }
    override fun onStop() { stopped = true; main.removeCallbacks(late); super.onStop() }
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = start(texture,width,height)
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = start(texture,width,height)
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (lastTexture === texture && !stopped) { displayed = true; describe() }
    }
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        if (lastTexture === texture) lastTexture = null
        val lease = current?.takeIf { it.texture === texture } ?: return true
        lease.releaseByWorker = true
        // TextureView will not release it: the worker hands it back after JNI cleanup.
        return false
    }
    private fun describe() {
        val value = summary ?: return
        label.text = if (displayed && value.startsWith("Vulkan present queued")) "$value; texture consumed" else value
    }

    private fun start(texture: SurfaceTexture, width: Int, height: Int) {
        if (attempted || width <= 0 || height <= 0 || isDestroyed || stopped) return
        if (!busy.compareAndSet(false,true)) {
            label.text = "Previous preview is retiring. Close and reopen to retry."
            return
        }
        attempted = true
        val lease = Lease(texture)
        lastTexture = texture; current = lease
        main.postDelayed(late,3500)
        worker.execute {
            val outcome = try {
                val surface = Surface(texture)
                try { System.loadLibrary("vesper_wsi"); presentOnce(surface) }
                finally { surface.release() }
            } catch (_: LinkageError) { "Unavailable: optional Vulkan preview library" }
              catch (_: RuntimeException) { "Unavailable: Android texture or native result" }
            main.post {
                main.removeCallbacks(late)
                if (lease.releaseByWorker) lease.texture.release()
                if (current === lease) current = null
                busy.set(false)
                if (!stopped && !isDestroyed && !lease.releaseByWorker && lastTexture === lease.texture) {
                    summary = outcome
                    describe()
                }
            }
        }
    }
    private external fun presentOnce(surface: Surface): String
    private companion object { val busy = AtomicBoolean(false) }
}
