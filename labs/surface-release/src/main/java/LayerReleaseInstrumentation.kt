// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Color
import android.graphics.HardwareBufferRenderer
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.SurfaceControl
import android.view.SurfaceView
import android.widget.FrameLayout
import java.time.Duration
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class SyntheticLayerActivity : Activity() {
    override fun onDestroy() {
        if(LayerReleaseInstrumentation.observed===this) LayerReleaseInstrumentation.observed=null
        super.onDestroy()
    }
    internal lateinit var synthetic: SurfaceView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        synthetic = SurfaceView(this)
        LayerReleaseInstrumentation.observed=this
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(synthetic, FrameLayout.LayoutParams(192, 192, Gravity.CENTER))
        })
    }
}

class LayerReleaseInstrumentation : Instrumentation() {
    private val first = intArrayOf(0xffe03030.toInt(),0xff20d040.toInt(),0xff3050e0.toInt(),0xffe0d020.toInt())
    private val second = intArrayOf(0xff20c0d0.toInt(),0xffe040b0.toInt(),0xffe09030.toInt(),0xffd0d0d0.toInt())
    private val firstPrime = intArrayOf(0xff107060.toInt(),0xffe08090.toInt(),0xff8060f0.toInt(),0xffe0e0e0.toInt())
    private val main = Handler(Looper.getMainLooper())
    private var optIn = false
    private class Nonpass(val phase:String): RuntimeException()
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        optIn = arguments?.getString("isolatedSyntheticLayerRelease") == "true"
        start()
    }
    override fun onStart() {
        val phase = try {
            demand(optIn && targetContext.packageName == "com.shamelessabyss.eidolith.syntheticlayer",
                "ISOLATED_EXPLICIT_OPT_IN_REQUIRED")
            demand(Build.HARDWARE in setOf("ranchu","goldfish"),"ISOLATED_EMULATOR_REQUIRED")
            demand(Build.VERSION.SDK_INT >= 34, "CAPABILITY_FIXTURE_REQUIRES_API34")
            runProbe()
            "PASS_EXACT_ONE_LAYER_REUSE"
        } catch (e:Nonpass) { e.phase }
          catch (_:Exception) { "NONPASS_PLATFORM_OR_TIMEOUT" }
          catch (_:LinkageError) { "NONPASS_PLATFORM_API" }
        finish(if (phase.startsWith("PASS_")) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("stream", "\nEIDOLITH_SYNTHETIC_LAYER_RELEASE: $phase\n") })
    }
    private fun demand(yes:Boolean,phase:String) { if (!yes) throw Nonpass(phase) }
    private fun <T> onUi(fn:()->T):T {
        val task = FutureTask(fn)
        demand(main.post(task),"NONPASS_MAIN_UNAVAILABLE")
        try { return task.get(2,TimeUnit.SECONDS) } finally { task.cancel(false) }
    }
    private fun within(ms:Long,test:()->Boolean):Boolean {
        val until = SystemClock.uptimeMillis()+ms
        do {
            if(test()) return true
            SystemClock.sleep(40)
        } while(SystemClock.uptimeMillis()<until)
        return false
    }
    private fun generate(b:HardwareBuffer,colors:IntArray,worker:ThreadPoolExecutor) {
        val node=RenderNode("fixed synthetic quadrants").apply { setPosition(0,0,192,192) }
        val c=node.beginRecording()
        val p=android.graphics.Paint()
        for (i in 0..3) {
            val x=(i%2)*96f; val y=(i/2)*96f
            p.color=colors[i]
            c.drawRect(x,y,x+96f,y+96f,p)
        }
        node.endRecording()
        HardwareBufferRenderer(b).use { renderer ->
            renderer.setContentRoot(node)
            val result=ArrayBlockingQueue<Boolean>(1)
            renderer.obtainRenderRequest().draw(worker) { r ->
                r.fence.use { f ->
                    result.offer(runCatching { r.status==HardwareBufferRenderer.RenderResult.SUCCESS &&
                        f.isValid && f.await(Duration.ofMillis(200)) && f.isValid &&
                        f.signalTime in 1L until Long.MAX_VALUE }.getOrDefault(false))
                }
            }
            demand(result.poll(2,TimeUnit.SECONDS)==true,"NONPASS_IMMUTABLE_PRODUCER_FENCE")
        }
    }
    private fun runProbe() {
        val worker=ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,ArrayBlockingQueue(2))
        var activity:SyntheticLayerActivity?=null
        var layer:SurfaceControl?=null
        var gate:EidolithSyntheticCompositorRelease?=null
        val buffers=ArrayList<HardwareBuffer>(2)
        val reuse=EidolithLayerSingleReuse()
        try {
            val a=onUi {
                val intent=Intent(targetContext,SyntheticLayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // No startActivitySync/waitForIdleSync: bounded readiness poll below.
                targetContext.startActivity(intent)
                intent
            }
            demand(a.component?.className == SyntheticLayerActivity::class.java.name,"NONPASS_TARGET")
            val target = within(4_000) {
                activity=onUi { observed }
                activity?.let { app -> onUi { app.hasWindowFocus() && app.synthetic.holder.surface.isValid } } == true
            }
            demand(target,"NONPASS_SYNTHETIC_WINDOW_FOCUS")
            val app=checkNotNull(activity)
            val origin=onUi {
                demand(app.synthetic.width==192 && app.synthetic.height==192,"NONPASS_GEOMETRY")
                IntArray(2).also(app.synthetic::getLocationOnScreen)
            }
            fun visible(colors:IntArray):Boolean {
                if(!onUi { observed===app && app.hasWindowFocus() && app.synthetic.holder.surface.isValid &&
                    IntArray(2).also(app.synthetic::getLocationOnScreen).contentEquals(origin) }) return false
                val bmp=uiAutomation.takeScreenshot() ?: return false
                try {
                    if(origin[0]<0 || origin[1]<0 || origin[0]+192>bmp.width || origin[1]+192>bmp.height) return false
                    for(i in 0..3) for(dx in -1..1) for(dy in -1..1) {
                        val px=bmp.getPixel(origin[0]+48+i%2*96+dx,origin[1]+48+i/2*96+dy)
                        val expected=colors[i]
                        if(Color.alpha(px)!=255 || intArrayOf(16,8,0).any { shift ->
                                kotlin.math.abs(((px shr shift) and 255)-((expected shr shift) and 255))>3
                            }) return false
                    }
                    return onUi { observed===app && app.hasWindowFocus() }
                } finally { bmp.recycle() } // no capture output/artifact
            }
            demand(within(2_000) { visible(IntArray(4){Color.BLACK}) },"NONPASS_CLEAN_BASELINE")
            val usage=HardwareBuffer.USAGE_COMPOSER_OVERLAY or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or
                HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
            for(colors in listOf(first,second)) {
                val b=HardwareBuffer.create(192,192,HardwareBuffer.RGBA_8888,1,usage)
                buffers.add(b)
                generate(b,colors,worker) // one render only, before any consumer
            }
            val l=onUi {
                val parent = app.synthetic.surfaceControl ?: throw Nonpass("NONPASS_NO_LAYER_PARENT")
                SurfaceControl.Builder().setName("Eidolith immutable synthetic layer").setParent(parent)
                    .setBufferSize(192,192).build().also { layer=it }
            }
            val g=onUi {
                EidolithSyntheticCompositorRelease.open(true,l,buffers[0],buffers[1],1,worker)
                    ?.also { gate=it } ?: throw Nonpass("NONPASS_RELEASE_ADMISSION")
            }
            fun show(index:Int)=onUi {
                demand(observed===app && app.hasWindowFocus(),"NONPASS_FOCUS_LOST")
                SurfaceControl.Transaction().use { tx ->
                    val t=g.register(tx,buffers[index],true) ?: throw Nonpass("NONPASS_TRANSACTION_STAGE")
                    try { tx.setLayer(l,1).setVisibility(l,true).apply() }
                    catch(e:RuntimeException) { g.noProofOfTransactionSubmission(t);throw e }
                    t
                }
            }
            val t1=show(0)
            demand(within(2_000) { visible(first) },"NONPASS_FIRST_NOT_VISIBLE")
            demand(!g.provedReleased(t1),"NONPASS_FIRST_RELEASED_BEFORE_REPLACEMENT")
            show(1)
            demand(within(2_000) { visible(second) },"NONPASS_SECOND_NOT_VISIBLE")
            demand(within(2_000) { g.provedReleased(t1) },"NONPASS_EXACT_FIRST_FENCE_UNPROVED")
            // Recheck placement/focus and B visibility immediately before granting the one
            // mutation permit. No other caller can register A, and A is not bound elsewhere.
            demand(visible(second),"NONPASS_SECOND_VISIBILITY_LOST")
            demand(reuse.begin(t1,g.provedReleased(t1)),"NONPASS_REUSE_AUTHORIZATION")
            generate(buffers[0],firstPrime,worker)
            demand(reuse.seal(t1),"NONPASS_REUSE_PRODUCER_SEAL")
            demand(visible(second),"NONPASS_SECOND_CHANGED_DURING_REPAINT")
            demand(reuse.consume(t1),"NONPASS_REUSE_ALREADY_CONSUMED")
            val t2=show(0)
            demand(t2!==t1 && !g.provedReleased(t1),"NONPASS_STALE_FIRST_TICKET")
            demand(within(2_000) { visible(firstPrime) },"NONPASS_FIRST_PRIME_NOT_VISIBLE")
        } finally {
            try {
                onUi {
                    gate?.close()
                    layer?.let { l ->
                        try { SurfaceControl.Transaction().use { it.setVisibility(l,false).reparent(l,null).apply() } }
                        finally { l.release() }
                    }
                    activity?.finish()
                }
            } finally {
                // Drop only our immutable references; platform retains its own. Never mutate/re-enrol.
                buffers.forEach(HardwareBuffer::close)
                worker.shutdown()
            }
        }
    }
    companion object {
        @Volatile internal var observed:SyntheticLayerActivity?=null
    }
}
