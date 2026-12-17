package com.shamelessabyss.vesperwake

import android.app.Activity
import android.graphics.SurfaceTexture
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import java.io.File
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
    private lateinit var preview: TextureView
    private var proofWritten=false
    private var computedBytes:ByteArray?=null
    private val strata by lazy { intent.getBooleanExtra("vesper-wsi-strata", false) }
    private val atlas by lazy { strata || intent.getBooleanExtra("vesper-wsi-atlas",false) }
    private val shadingLabel get() = if (strata) "EIDOLITH Strata" else "Vulkan atlas"
    private val qualification by lazy {
        intent.getStringExtra("vesper-wsi-qualification")?.takeIf { it.matches(Regex("[0-9a-f]{16}")) }
    }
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
            text = if(atlas) "$shadingLabel: waiting for a window" else "Isolated Vulkan diagnostic: waiting for a window"
            setTextColor(-1); setBackgroundColor(0xd8171026.toInt()); textSize = 18f
        }
        preview = TextureView(this).apply { surfaceTextureListener = this@WsiPreviewActivity }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(0xff11111b.toInt())
            addView(preview, FrameLayout.LayoutParams(-1,-1))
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
        val consumed=displayed && (value.startsWith("Vulkan present queued") || value.startsWith("Vulkan atlas queued"))
        label.text=if(consumed) "${if (strata) shadingLabel else value}; texture consumed" else value
        val name=qualification
        if(consumed && name!=null && !proofWritten) {
            val bmp=preview.getBitmap(64,64) ?: return
            try {
                val pixel=bmp.getPixel(32,32)
                val red=Color.red(pixel); val green=Color.green(pixel); val blue=Color.blue(pixel)
                val valid=if(strata) computedBytes?.let { strataMatches(bmp,it) } == true
                    else if(atlas) atlasMatches(bmp) else red>30 && blue>65 && blue>=red+20 && green<=red-15 &&
                    listOf(16,32,48).all { x -> listOf(16,32,48).all { y -> bmp.getPixel(x,y)==pixel } }
                if(valid) {
                    if(atlas) {
                        val bytes=computedBytes ?: return
                        require(bytes.size==4096)
                        File(cacheDir,"wsi-$name.rgba").writeBytes(bytes)
                    }
                    File(cacheDir,"wsi-$name.png").outputStream().use { proofWritten=bmp.compress(Bitmap.CompressFormat.PNG,100,it) }
                    if(proofWritten) Log.i("VesperWSI","Qualified Vulkan output in consumed Android texture")
                }
            } finally { bmp.recycle() }
        }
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
            val bytes=if(atlas) ByteArray(4096) else null
            val outcome = try {
                val surface = Surface(texture)
                try {
                    System.loadLibrary("vesper_wsi")
                    if(bytes!=null) presentAtlas(surface,program(),bytes) else presentOnce(surface)
                } finally { surface.release() }
            } catch (_: LinkageError) { "Unavailable: optional Vulkan preview library" }
              catch (_: RuntimeException) { "Unavailable: Android texture or native result" }
              catch (_: java.io.IOException) { "Unavailable: packaged atlas shader" }
            Log.i("VesperWSI", outcome)
            main.post {
                main.removeCallbacks(late)
                if (lease.releaseByWorker) lease.texture.release()
                if (current === lease) current = null
                busy.set(false)
                if (!stopped && !isDestroyed && !lease.releaseByWorker && lastTexture === lease.texture) {
                    computedBytes=if(outcome=="Vulkan atlas queued") bytes else null
                    summary = outcome
                    describe()
                }
            }
        }
    }
    private fun program():ByteArray=assets.open(if (strata) "eidolith_strata.spv" else "terrain_atlas.spv").use { source ->
        val data=ByteArray(65537)
        var n=0
        while(n<data.size) {
            val read=source.read(data,n,data.size-n)
            if(read<=0) break
            n+=read
        }
        require(n in 20..65536 && n%4==0)
        data.copyOf(n)
    }
    private external fun presentOnce(surface: Surface): String
    private external fun presentAtlas(surface:Surface,shader:ByteArray,evidence:ByteArray):String
    private companion object { val busy = AtomicBoolean(false) }
}

/** Safely inside tiles: positive violet ore, green moss, warm earth, invalid magenta and obsidian. */
fun atlasMatches(b:Bitmap):Boolean {
    if(b.width<32 || b.height<32) return false
    val probes=listOf(
        Triple(4,4,Color.rgb(13,9,34)), Triple(12,4,Color.rgb(84,121,104)),
        Triple(4,12,Color.rgb(80,54,81)), Triple(20,12,Color.rgb(209,140,237)),
        Triple(4,20,Color.rgb(41,36,63)), Triple(12,20,Color.rgb(209,140,237)),
        Triple(4,28,Color.rgb(21,17,39)), Triple(28,28,Color.rgb(255,0,255))
    )
    return probes.all { (x,y,expect) ->
        val c=b.getPixel(b.width*x/32,b.height*y/32)
        kotlin.math.abs(Color.red(c)-Color.red(expect))<=8 &&
            kotlin.math.abs(Color.green(c)-Color.green(expect))<=8 &&
            kotlin.math.abs(Color.blue(c)-Color.blue(expect))<=8
    }
}

/** Compare sampled Android-consumed texels against the submitted GPU readback, not UI labels. */
fun strataMatches(texture: Bitmap, rgba: ByteArray): Boolean {
    if (texture.width != 64 || texture.height != 64 || rgba.size != 4096) return false
    for (y in intArrayOf(3, 12, 20, 28)) for (x in intArrayOf(3, 12, 20, 28)) {
        val offset=4*(y*32+x)
        val c=texture.getPixel(2*x+1, 2*y+1)
        if (kotlin.math.abs(Color.red(c)-(rgba[offset].toInt() and 255)) > 10 ||
            kotlin.math.abs(Color.green(c)-(rgba[offset+1].toInt() and 255)) > 10 ||
            kotlin.math.abs(Color.blue(c)-(rgba[offset+2].toInt() and 255)) > 10) return false
    }
    return true
}
