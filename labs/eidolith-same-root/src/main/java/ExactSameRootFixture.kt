// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.*
import android.hardware.HardwareBuffer
import android.os.*
import android.view.*
import android.widget.FrameLayout
import java.time.Duration
import java.util.concurrent.*

private const val W=974
private const val H=654
private val FILTER_FREE=Paint().apply { isDither=false; isFilterBitmap=false; isAntiAlias=false }

/** Dedicated test manifest only. Registration with the actual isolated harness is external. */
class ExactSameRootFixtureActivity:Activity() {
    internal lateinit var scene:View
    internal var driver:ExactSameRootDriver?=null
    internal var image:Bitmap?=null
    internal var resumed=false
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        scene=object:View(this) {
            override fun onDraw(canvas:Canvas) {
                canvas.drawColor(Color.BLACK)
                image?.let { canvas.drawBitmap(it,0f,0f,FILTER_FREE) }
                driver?.observeDraw()
            }
            override fun onDetachedFromWindow() { driver?.revoke(); super.onDetachedFromWindow() }
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(scene,FrameLayout.LayoutParams(W,H,Gravity.CENTER))
        })
        current=this
    }
    override fun onResume() { super.onResume(); resumed=true }
    override fun onPause() { resumed=false; driver?.revoke(); super.onPause() }
    override fun onWindowFocusChanged(hasFocus:Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(!hasFocus) driver?.revoke()
    }
    override fun onDestroy() {
        driver?.revoke()
        if(current===this) current=null
        super.onDestroy()
    }
    internal companion object { var current:ExactSameRootFixtureActivity?=null }
}

internal class ExactSameRootDriver(
    private val a:ExactSameRootFixtureActivity, private val gate:SameRootReadiness,
    private val handler:Handler,
):FrozenRootDriver {
    private var ordinal=0L
    @Volatile var status=SameRootReadiness.Status.NOT_ATTACHED
        private set
    override val decor:View get()=a.window.decorView
    override fun <T> main(action:()->T):T {
        if(Looper.myLooper()===Looper.getMainLooper()) return action()
        val task=FutureTask(action)
        check(handler.post(task))
        return try { task.get(1500,TimeUnit.MILLISECONDS) } finally { task.cancel(false) }
    }
    private fun live():SameRootReadiness.Draw {
        check(Looper.myLooper()===Looper.getMainLooper())
        val v=a.scene
        val screen=IntArray(2).also(v::getLocationOnScreen)
        val window=IntArray(2).also(v::getLocationInWindow)
        val surface=IntArray(2).also(v::getLocationInSurface)
        val rootSurface=IntArray(2).also(decor::getLocationInSurface)
        val rootWindow=IntArray(2).also(decor::getLocationInWindow)
        val visible=Rect()
        val display=v.display
        val mode=display?.mode
        // At admitted rotation zero, compare against actual current display mode.
        // Require no surface/window offset ambiguity; no computed compensation.
        val exactLocal=window.contentEquals(surface) && rootSurface.all{it==0} && rootWindow.all{it==0}
        var ancestor:View?=v
        while(ancestor!=null && ancestor.matrix.isIdentity && ancestor.scrollX==0 && ancestor.scrollY==0)
            ancestor=ancestor.parent as? View
        val whole=v.getLocalVisibleRect(visible) && visible==Rect(0,0,W,H) && v.isShown &&
            decor.isShown && decor.isHardwareAccelerated && decor.rootView===decor
        return SameRootReadiness.Draw(a,decor.windowToken,decor.rootSurfaceControl,
            SameRootReadiness.Scope(v.width,v.height,whole,exactLocal && ancestor==null,
                display?.displayId?:-1,display?.rotation?:-1,screen[0],screen[1],mode?.physicalWidth?:0,mode?.physicalHeight?:0,
                surface[0],surface[1],decor.width,decor.height,window[0],window[1],decor.width,decor.height),
            ordinal,a.resumed,v.hasWindowFocus() && decor.hasWindowFocus(),
            v.isAttachedToWindow && decor.isAttachedToWindow && v.windowToken===decor.windowToken &&
                v.rootSurfaceControl===decor.rootSurfaceControl)
    }
    fun observeDraw() {
        ordinal++
        status=gate.observe(SystemClock.elapsedRealtimeNanos(),live())
        if(status==SameRootReadiness.Status.FIRST_EXACT_DRAW) a.scene.postInvalidateOnAnimation()
    }
    fun deadline() { status=gate.onDeadline(SystemClock.elapsedRealtimeNanos()) }
    fun revoke() { gate.invalidate() }
    fun pose():DiagnosticSiblingPose?=main {
        val d=live()
        if(status!=SameRootReadiness.Status.READY ||
            gate.revalidate(SystemClock.elapsedRealtimeNanos(),d)!=SameRootReadiness.Status.READY) return@main null
        val s=d.scope
        DiagnosticSiblingPose(DiagnosticSiblingGeometry(s.windowW,s.windowH,s.windowX,s.windowY,W,H,0,0,W,H),
            1,1,0,1,1,1,d.ordinal,1,1)
    }
    override fun revalidate(pose:DiagnosticSiblingPose):FrozenRootDriver.Origin?=main {
        val d=live()
        if(gate.revalidate(SystemClock.elapsedRealtimeNanos(),d)!=SameRootReadiness.Status.READY) return@main null
        val s=d.scope
        val g=pose.geometry
        if(g.rootW!=s.windowW || g.rootH!=s.windowH || g.x!=s.windowX || g.y!=s.windowY ||
            pose.drawNonce !in 1..d.ordinal) return@main null
        FrozenRootDriver.Origin(s.screenX,s.screenY,s.displayId)
    }
    override fun selectUnderlay(bitmap:Bitmap?) {
        check(Looper.myLooper()===Looper.getMainLooper())
        a.image=bitmap
        a.scene.invalidate()
    }
    override fun awaitBlackRootWithNativeVisible(pose:DiagnosticSiblingPose,timeoutMs:Long)=copyRoot(pose,null,timeoutMs)
    override fun awaitPreparedUnderlay(pose:DiagnosticSiblingPose,bitmap:Bitmap,timeoutMs:Long)=copyRoot(pose,bitmap,timeoutMs)
    private fun copyRoot(pose:DiagnosticSiblingPose,bitmap:Bitmap?,timeoutMs:Long):Boolean {
        val origin=revalidate(pose) ?: return false
        val end=SystemClock.uptimeMillis()+timeoutMs
        val expected=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888).apply { density=Bitmap.DENSITY_NONE }
        Canvas(expected).apply {
            drawColor(Color.BLACK)
            bitmap?.let { drawBitmap(it,0f,0f,FILTER_FREE) }
        }
        repeat(4) {
            if(SystemClock.uptimeMillis()>=end || revalidate(pose)!=origin) return false
            val actual=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888)
            val result=ArrayBlockingQueue<Int>(1)
            main {
                check(revalidate(pose)==origin)
                val g=pose.geometry
                PixelCopy.request(a.window,Rect(g.x,g.y,g.x+W,g.y+H),actual,{result.offer(it)},handler)
            }
            val remaining=end-SystemClock.uptimeMillis()
            // Unknown callback completion: abandon private bitmap, never recycle while PixelCopy might write.
            if(remaining<=0) return false
            val code=result.poll(remaining,TimeUnit.MILLISECONDS) ?: return false
            val equal=try {
                if(code!=PixelCopy.SUCCESS) false else {
                    val ar=IntArray(W)
                    val ex=IntArray(W)
                    (0 until H).all { y ->
                        actual.getPixels(ar,0,W,0,y,W,1); expected.getPixels(ex,0,W,0,y,W,1)
                        ar.contentEquals(ex)
                    }
                }
            } finally { actual.recycle() }
            if(equal) return revalidate(pose)==origin
            SystemClock.sleep(45)
        }
        return false
    }
}

/** Counterparty to the scene: one producer submission per initial role, no reuse API. */
private class PreparationRootLost:RuntimeException()
private class OneShotApprovedBuffers {
    private val owner=ArrayList<HardwareBuffer>(4)
    private var sealed=false
    fun prepare(p:ApprovedPlanes,pose:DiagnosticSiblingPose,isExactRoot:()->Boolean):FrozenImmutableInputs {
        fun requireCurrent() { if(!isExactRoot()) throw PreparationRootLost() }
        check(!sealed && owner.isEmpty() && pose.geometry.logicalBytes==10_191_936L)
        val worker=ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,ArrayBlockingQueue(2))
        val flags=HardwareBuffer.USAGE_COMPOSER_OVERLAY or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or
            HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        check(HardwareBuffer.isSupported(W,H,HardwareBuffer.RGBA_8888,1,flags))
        try {
            listOf(p.background,p.terrain,p.terrain,p.front).forEach { bmp ->
                requireCurrent() // immediate before the allocation, never after a sleep or a previous role
                val b=HardwareBuffer.create(W,H,HardwareBuffer.RGBA_8888,1,flags)
                owner.add(b)
                val n=RenderNode("exact immutable same-root fixture").apply { setPosition(0,0,W,H) }
                n.beginRecording().apply {
                    drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR)
                    drawBitmap(bmp,0f,0f,FILTER_FREE)
                }
                n.endRecording()
                HardwareBufferRenderer(b).use { r ->
                    r.setContentRoot(n)
                    val result=ArrayBlockingQueue<Boolean>(1)
                    val request=r.obtainRenderRequest().setColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                    requireCurrent() // independent fresh check after setup, immediately before producer enqueue
                    request.draw(worker) { receipt ->
                        receipt.fence.use { f ->
                            result.offer(runCatching {
                                receipt.status==HardwareBufferRenderer.RenderResult.SUCCESS && f.isValid &&
                                    f.await(Duration.ofMillis(200)) && f.isValid && f.signalTime in 1L until Long.MAX_VALUE
                            }.getOrDefault(false))
                        }
                    }
                    check(result.poll(2,TimeUnit.SECONDS)==true)
                    requireCurrent() // never seal/publish a role after sticky root loss
                }
            }
        } finally { worker.shutdown() }
        val ids=owner.map { it.id }.toLongArray()
        sealed=true
        return FrozenImmutableInputs(owner[0],owner[1],owner[2],owner[3]) { approved, requested, actual ->
            sealed && approved===p && requested==pose && actual.contentEquals(ids)
        }
    }
    companion object {
        // Process-lifetime one-shot hold, even on timeout; no consumer release is asserted.
        private var singleton:OneShotApprovedBuffers?=null
        @Synchronized fun take():OneShotApprovedBuffers? {
            if(singleton!=null) return null
            return OneShotApprovedBuffers().also { singleton=it }
        }
    }
}

/** Only caller is a future isolated trusted instrumentation harness; no owner-phone entrypoint. */
private fun runExactSameRootFixture(i:Instrumentation):String {
    if(i.targetContext.packageName!="com.shamelessabyss.eidolith.syntheticlayer" ||
        Build.VERSION.SDK_INT<34 || Build.HARDWARE !in setOf("ranchu","goldfish") ||
        Looper.myLooper()===Looper.getMainLooper()) return "NONPASS_ISOLATED_DEVICE"
    try {
        val handler=Handler(Looper.getMainLooper())
        val begin=SystemClock.elapsedRealtimeNanos()
        val gate=SameRootReadiness(true,begin)
        i.targetContext.startActivity(Intent(i.targetContext,ExactSameRootFixtureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        var driver:ExactSameRootDriver?=null
        while(SystemClock.elapsedRealtimeNanos()-begin<4_000_000_000) {
            val task=FutureTask {
                if(driver==null) ExactSameRootFixtureActivity.current?.let { a ->
                    driver=ExactSameRootDriver(a,gate,handler)
                    a.driver=driver
                    a.scene.invalidate()
                }
                driver?.pose()
            }
            if(!handler.post(task)) return "NONPASS_UI_UNAVAILABLE"
            val remain=4_000_000_000-(SystemClock.elapsedRealtimeNanos()-begin)
            val pose=try { task.get(remain.coerceIn(1,500_000_000),TimeUnit.NANOSECONDS) }
                      finally { task.cancel(false) }
            if(pose!=null) {
                val d=checkNotNull(driver)
                val p=ApprovedCompactPlanes(i.targetContext).build()
                if(d.revalidate(pose)==null) return "NONPASS_ROOT_REVOKED"
                val owner=OneShotApprovedBuffers.take() ?: return "NONPASS_ALREADY_ATTEMPTED"
                val inputs=owner.prepare(p,pose) { d.revalidate(pose)!=null }
                return FrozenSameRootScene(i,d).verify(pose,inputs,p)
            }
            SystemClock.sleep(25)
        }
        driver?.let { d -> d.main { d.deadline() } }
        return "NONPASS_ROOT_FOCUS_GEOMETRY"
    } catch(_:PreparationRootLost) { return "NONPASS_PREPARATION_ROOT_REVOKED" }
      catch(_:TimeoutException) { return "NONPASS_NO_UI_OR_BUFFER_RECEIPT" }
      catch(_:RuntimeException) { return "NONPASS_PLATFORM_OR_BUFFER_RECEIPT" }
      catch(_:LinkageError) { return "NONPASS_PUBLIC_CAPABILITY" }
}

/** Never consumes a boolean extra. Official qualification is hosted receipt plus this exact result. */
class ExactSameRootFixtureInstrumentation:Instrumentation() {
    override fun onCreate(args:Bundle?) { super.onCreate(args); start() }
    override fun onStart() {
        val status=runExactSameRootFixture(this).substringBefore(';')
        finish(if(status=="PASS_SAME_ROOT_ORDERED_COMPOSITOR") Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("stream","\nEIDOLITH_SAME_ROOT: $status\n") })
    }
}
