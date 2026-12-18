// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareBufferRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.SurfaceControl
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import java.time.Duration
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

private const val W=974
private const val H=654
private const val PRIME_COLOR=0xffff00d7.toInt()
private fun Canvas.primeStamp()=drawRect(2f,2f,6f,6f,Paint().apply {
    color=PRIME_COLOR; isAntiAlias=false; isDither=false
})
internal class PlaneView(c:android.content.Context):View(c) {
    private val paint=Paint().apply { isFilterBitmap=false; isAntiAlias=false; isDither=false }
    private var plane:Bitmap?=null
    fun drawPlane(bitmap:Bitmap?) { plane=bitmap; invalidate() }
    override fun onDraw(c:Canvas) { plane?.let { c.drawBitmap(it,0f,0f,paint) } }
}
class SyntheticLayerActivity:Activity() {
    internal lateinit var back:PlaneView
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        back=PlaneView(this)
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(back,FrameLayout.LayoutParams(W,H,Gravity.CENTER))
        })
        LayerReleaseInstrumentation.observed=this
    }
    override fun onDestroy() {
        if(LayerReleaseInstrumentation.observed===this) LayerReleaseInstrumentation.observed=null
        super.onDestroy()
    }
}
class LayerReleaseInstrumentation:Instrumentation() {
    private val main=Handler(Looper.getMainLooper())
    private class Nonpass(val phase:String):RuntimeException()
    private var optIn=false
    private var panelReceipt:String?=null
    override fun onCreate(args:Bundle?) {
        super.onCreate(args)
        optIn=args?.getString("isolatedApprovedCompactLayer")=="true"
        start()
    }
    override fun onStart() {
        val status=try {
            need(optIn && targetContext.packageName=="com.shamelessabyss.eidolith.syntheticlayer","NONPASS_OPT_IN")
            need(Build.VERSION.SDK_INT>=34 && Build.HARDWARE in setOf("ranchu","goldfish"),"NONPASS_CAPABILITY")
            val planes=try { ApprovedCompactPlanes(targetContext).build() }
                       catch (_:Exception) { throw Nonpass("NONPASS_FIXTURE_PIN") }
            probe(planes)
            "PASS_APPROVED_COMPACT_LAYER_REUSE"
        } catch(e:Nonpass) { e.phase } catch(_:Exception) { "NONPASS_PLATFORM_OR_TIMEOUT" }
          catch(_:LinkageError) { "NONPASS_PLATFORM_API" }
        finish(if(status.startsWith("PASS_")) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply {
                val detail=panelReceipt?.takeIf { status=="NONPASS_PANEL_ALIGNMENT" }
                    ?.let { "EIDOLITH_APPROVED_PANEL_DIAGNOSTIC: $it\n" }.orEmpty()
                putString("stream","\nEIDOLITH_APPROVED_COMPACT_LAYER: $status\n$detail")
            })
    }
    private fun need(ok:Boolean,phase:String) { if(!ok) throw Nonpass(phase) }
    private fun <T> ui(fn:()->T):T {
        val task=FutureTask(fn)
        need(main.post(task),"NONPASS_UI_UNAVAILABLE")
        return try { task.get(2,TimeUnit.SECONDS) } finally { task.cancel(false) }
    }
    private fun within(ms:Long,test:()->Boolean):Boolean {
        val end=SystemClock.uptimeMillis()+ms
        do {
            if(test()) return true
            SystemClock.sleep(45)
        } while(SystemClock.uptimeMillis()<end)
        return false
    }
    private fun differentInsets(root:View, panel:View, mask:Int):Boolean {
        val first=root.rootWindowInsets ?: return false
        val second=panel.rootWindowInsets ?: return false
        return first.getInsets(mask)!=second.getInsets(mask)
    }
    private fun produce(buffer:HardwareBuffer, pixels:Bitmap, worker:ThreadPoolExecutor,prime:Boolean=false) {
        val n=RenderNode("approved compact immutable source").apply { setPosition(0,0,W,H) }
        val c=n.beginRecording()
        c.drawColor(Color.TRANSPARENT,android.graphics.PorterDuff.Mode.CLEAR)
        c.drawBitmap(pixels,0f,0f,Paint().apply { isDither=false;isFilterBitmap=false;isAntiAlias=false })
        if(prime) c.primeStamp()
        n.endRecording()
        HardwareBufferRenderer(buffer).use { renderer ->
            renderer.setContentRoot(n)
            val result=ArrayBlockingQueue<Boolean>(1)
            val req=renderer.obtainRenderRequest()
                .setColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
            req.draw(worker) { r ->
                r.fence.use { f ->
                    result.offer(runCatching {
                        r.status==HardwareBufferRenderer.RenderResult.SUCCESS && f.isValid &&
                            f.await(Duration.ofMillis(200)) && f.isValid &&
                            f.signalTime in 1L until Long.MAX_VALUE
                    }.getOrDefault(false))
                }
            }
            need(result.poll(2,TimeUnit.SECONDS)==true,"NONPASS_PRODUCER_FENCE")
        }
    }
    private fun probe(planes:ApprovedPlanes) {
        val worker=ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,ArrayBlockingQueue(2))
        var app:SyntheticLayerActivity?=null
        var panel:PlaneView?=null
        var sc:SurfaceControl?=null
        var ledger:EidolithSyntheticCompositorRelease?=null
        val buffers=ArrayList<HardwareBuffer>(2)
        var scratch:Bitmap?=null
        try {
            ui { targetContext.startActivity(Intent(targetContext,SyntheticLayerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            need(within(4_000) {
                ui {
                    app=observed
                    app?.let { it.hasWindowFocus() && it.back.width==W && it.back.height==H &&
                        it.back.rootSurfaceControl!=null }==true
                }
            },"NONPASS_ROOT_FOCUS_GEOMETRY")
            val a=checkNotNull(app)
            val back=a.back
            fun screen(v:View)=IntArray(2).also(v::getLocationOnScreen)
            val org=ui { screen(back) }
            val rootOffset=ui { IntArray(2).also(back::getLocationInWindow) }
            val initialRoot=ui { checkNotNull(back.rootSurfaceControl) }
            val overlay=ui {
                // TYPE_APPLICATION_PANEL with the Activity's token and no LAYOUT_IN_SCREEN
                // is laid out in its attached window's frame. TOP|LEFT offsets use that frame.
                val decor=a.window.decorView
                val decorOffset=IntArray(2).also(decor::getLocationInWindow)
                val anchor=ApprovedAttachedPanelAnchor.fromRootFrame(decorOffset[0],decorOffset[1],
                    decor.width,decor.height,rootOffset[0],rootOffset[1],W,H)
                    ?: throw Nonpass("NONPASS_PANEL_ROOT_ANCHOR")
                PlaneView(a).also { v ->
                    panel=v
                    a.windowManager.addView(v,WindowManager.LayoutParams(W,H,
                        WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        token=back.windowToken
                        gravity=Gravity.TOP or Gravity.LEFT
                        x=anchor.x
                        y=anchor.y
                    })
                }
            }
            fun validOnUi():Boolean =
                observed===a && a.hasWindowFocus() && !a.isFinishing &&
                    back.isAttachedToWindow && overlay.isAttachedToWindow &&
                    back.rootSurfaceControl===initialRoot && back.width==W && back.height==H &&
                    overlay.width==W && overlay.height==H && screen(back).contentEquals(org) &&
                    screen(overlay).contentEquals(org) && back.display?.displayId==0 && overlay.display?.displayId==0 &&
                    IntArray(2).also(back::getLocationInWindow).contentEquals(rootOffset)
            fun validGeometry():Boolean=ui(::validOnUi)
            val audit=ApprovedPanelDiagnostics()
            fun recordUnqualifiedOnUi() {
                val bpos=screen(back); val fpos=screen(overlay)
                audit.note(ApprovedPanelDiagnostics.mask(
                    observed===a, a.hasWindowFocus(), !a.isFinishing,
                    back.isAttachedToWindow, overlay.isAttachedToWindow,
                    back.rootSurfaceControl===initialRoot,
                    back.width==W && back.height==H, overlay.width==W && overlay.height==H,
                    bpos[0]==org[0], bpos[1]==org[1], fpos[0]==org[0], fpos[1]==org[1],
                    back.display?.displayId==0 && overlay.display?.displayId==0,
                    IntArray(2).also(back::getLocationInWindow).contentEquals(rootOffset),
                ), ApprovedPanelDiagnostics.mask(
                    back.rootWindowInsets!=null && overlay.rootWindowInsets!=null,
                    differentInsets(back,overlay,android.view.WindowInsets.Type.systemBars()),
                    differentInsets(back,overlay,android.view.WindowInsets.Type.displayCutout()),
                    (overlay.layoutParams as? WindowManager.LayoutParams)?.format==PixelFormat.TRANSLUCENT,
                ))
            }
            val panelOk=within(2_000) {
                ui {
                    val exact=validOnUi() // the original gate, unchanged
                    if(!exact) recordUnqualifiedOnUi()
                    exact
                }
            }
            if(!panelOk) panelReceipt=audit.receipt()
            need(panelOk,"NONPASS_PANEL_ALIGNMENT")
            val layer=ui {
                SurfaceControl.Builder().setName("approved compact isolated terrain").setBufferSize(W,H)
                    .build().also { l ->
                        sc=l
                        need(validOnUi(),"NONPASS_PANEL_ALIGNMENT")
                        val tx=initialRoot.buildReparentTransaction(l) ?: throw Nonpass("NONPASS_ROOT_ATTACH")
                        tx.use { it.setLayer(l,1).setPosition(l,rootOffset[0].toFloat(),rootOffset[1].toFloat()).apply() }
                    }
            }
            val flags=HardwareBuffer.USAGE_COMPOSER_OVERLAY or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or
                HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
            for (image in listOf(planes.a0,planes.terrain)) {
                need(validGeometry(),"NONPASS_SCOPE_CHANGED")
                val b=HardwareBuffer.create(W,H,HardwareBuffer.RGBA_8888,1,flags)
                buffers.add(b)
                produce(b,image,worker)
            }
            val g=ui { EidolithSyntheticCompositorRelease.open(true,layer,buffers[0],buffers[1],1,worker)
                ?.also { ledger=it } ?: throw Nonpass("NONPASS_RELEASE_ADMISSION") }
            fun phase(bg:Bitmap?,fg:Bitmap?) { ui { back.drawPlane(bg); overlay.drawPlane(fg) } }
            fun show(i:Int)=ui {
                need(validOnUi(),"NONPASS_SCOPE_CHANGED")
                val tx=SurfaceControl.Transaction()
                // applyTransactionOnDraw transfers ownership only on true; no submission on false.
                var transferred=false
                try {
                    val t=g.register(tx,buffers[i],true) ?: throw Nonpass("NONPASS_STAGE_BUFFER")
                    try {
                        tx.setVisibility(layer,true).setDataSpace(layer,android.hardware.DataSpace.DATASPACE_SRGB)
                        transferred=initialRoot.applyTransactionOnDraw(tx)
                        if(!transferred) throw Nonpass("NONPASS_STAGE_ATOMIC_DRAW")
                        back.invalidate()
                    } finally {
                        if(!transferred) g.noProofOfTransactionSubmission(t)
                    }
                    t
                } finally { if(!transferred) tx.close() }
            }
            val seen=IntArray(W)
            val expected=IntArray(W)
            val mat=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888).apply { density=Bitmap.DENSITY_NONE }.also { scratch=it }
            fun visible(source:Bitmap,code:String,prime:Boolean=false) {
                val c=Canvas(mat)
                c.drawColor(Color.BLACK)
                c.drawBitmap(source,0f,0f,null)
                if(prime) c.primeStamp()
                need(within(2_300) {
                    need(validGeometry(),"NONPASS_SCOPE_CHANGED")
                    val cap=uiAutomation.takeScreenshot() ?: return@within false
                    try {
                        if(org[0]<0 || org[1]<0 || org[0]+W>cap.width || org[1]+H>cap.height) return@within false
                        for(y in 0 until H) {
                            cap.getPixels(seen,0,W,org[0],org[1]+y,W,1)
                            mat.getPixels(expected,0,W,0,y,W,1)
                            if(!seen.contentEquals(expected)) return@within false
                        }
                        need(validGeometry(),"NONPASS_SCOPE_CHANGED")
                        true
                    } finally { cap.recycle() }
                },code)
            }
            phase(null,null)
            val t1=show(0)
            visible(planes.a0,"NONPASS_A0_COMPOSITE")
            need(!g.provedReleased(t1),"NONPASS_EARLY_CONSUMER_RELEASE")
            phase(planes.background,planes.front)
            show(1)
            visible(planes.a0,"NONPASS_B_COMPOSITE")
            // Directly witness independent visible lower and upper planes, with B held untouched.
            phase(planes.background,null)
            visible(planes.withoutFront,"NONPASS_FOREGROUND_CONTROL")
            phase(null,planes.front)
            visible(planes.withoutBackground,"NONPASS_BACKGROUND_CONTROL")
            phase(planes.background,planes.front)
            visible(planes.a0,"NONPASS_B_RESTORED")
            need(within(2_000) { g.provedReleased(t1) },"NONPASS_CONSUMER_FENCE")
            val one=EidolithLayerSingleReuse()
            need(validGeometry() && one.begin(t1,g.provedReleased(t1)),"NONPASS_SINGLE_REUSE_ADMISSION")
            need(validGeometry() && g.provedReleased(t1),"NONPASS_SCOPE_CHANGED")
            produce(buffers[0],planes.a1,worker,prime=true)
            need(one.seal(t1),"NONPASS_SINGLE_REUSE_SEAL")
            visible(planes.a0,"NONPASS_B_DURING_REPAINT")
            phase(null,null)
            need(one.consume(t1),"NONPASS_SINGLE_REUSE_CONSUME")
            val t2=show(0)
            need(t2!==t1 && !g.provedReleased(t1),"NONPASS_STALE_RELEASE")
            // With the B overlays off, stale B cannot pass the expected intact scene.
            visible(planes.a1,"NONPASS_A1_COMPOSITE",prime=true)
        } finally {
            try {
                ui {
                    ledger?.close()
                    sc?.let { l ->
                        try { SurfaceControl.Transaction().use { it.setVisibility(l,false).reparent(l,null).apply() } }
                        finally { l.release() }
                    }
                    panel?.takeIf { it.isAttachedToWindow }?.let { app?.windowManager?.removeViewImmediate(it) }
                    app?.finish()
                }
            } finally {
                scratch?.recycle()
                buffers.forEach(HardwareBuffer::close)
                worker.shutdown()
            }
        }
    }
    companion object { @Volatile internal var observed:SyntheticLayerActivity?=null }
}
