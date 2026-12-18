// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** One visible, separately owned Surface, and one dedicated JNI owner for both checks. */
internal class EidolithInteropTextureDriver(private val activity:Activity):
    EidolithInteropScreenDriver,TextureView.SurfaceTextureListener {
    private class Run(val texture:SurfaceTexture,val surface:Surface,val observer:EidolithInteropScreenObserver,
                      val width:Int,val height:Int) {
        val cancelled=AtomicBoolean()
        var ownsDetachedTexture=false // UI owner only.
    }
    private val owner=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor { task ->
        Thread(task,"eidolith-interop-diagnostic").apply { isDaemon=true }
    }
    private var active:Run?=null
    private var closed=false

    override val scene=TextureView(activity).apply {
        isOpaque=true
        isFocusable=false
        importantForAccessibility=android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        surfaceTextureListener=this@EidolithInteropTextureDriver
    }

    override fun start(observer:EidolithInteropScreenObserver) {
        assertUi()
        if(closed || active!=null) {
            fail(observer,EidolithInteropExplanation.PREVIOUS_RUN_DRAINING)
            return
        }
        val texture=if(scene.isAvailable) scene.surfaceTexture else null
        if(texture==null) {
            fail(observer,EidolithInteropExplanation.SCENE_NOT_READY)
            return
        }
        val surface=Surface(texture)
        if(!surface.isValid) {
            surface.release()
            fail(observer,EidolithInteropExplanation.SCENE_NOT_READY)
            return
        }
        val run=Run(texture,surface,observer,scene.width,scene.height)
        active=run
        try {
            worker.execute {
                try {
                    if(!run.cancelled.get()) {
                        val first=check(run,observer,EidolithInteropCheck.NATIVE_BUFFER,
                            EidolithInteropQualification.Mode.SENTINEL,"EIDOLITH_ANDROID_AHB_PASS",63,
                            EidolithInteropExplanation.IMMUTABLE_BUFFER_READY)
                        val terrain=first && !run.cancelled.get() && check(run,observer,EidolithInteropCheck.TERRAIN_COPY,
                            EidolithInteropQualification.Mode.TERRAIN_COPY,"EIDOLITH_ANDROID_TERRAIN_COPY_PASS",147456,
                            EidolithInteropExplanation.TERRAIN_COPY_MATCHED)
                        if(terrain && !run.cancelled.get()) runBenchmark(run,observer)
                    }
                } finally {
                    try { run.surface.release() } finally {
                        owner.post {
                            if(active===run) active=null
                            if(run.ownsDetachedTexture) run.texture.release()
                            if(!run.cancelled.get()) observer.finished()
                        }
                    }
                }
            }
        } catch(_:java.util.concurrent.RejectedExecutionException) {
            active=null
            run.surface.release()
            fail(observer,EidolithInteropExplanation.PREVIEW_UNAVAILABLE)
        }
    }

    private fun check(run:Run,observer:EidolithInteropScreenObserver,step:EidolithInteropCheck,
                      mode:EidolithInteropQualification.Mode,passMarker:String,expectedCount:Int,
                      success:EidolithInteropExplanation):Boolean {
        observer.update(step,EidolithInteropState.RUNNING)
        val verdict=try {
            EidolithInteropQualification.runCancellable(mode,activity.assets,run.surface,{ run.cancelled.get() })
        } catch(_:LinkageError) {
            if(!run.cancelled.get()) observer.update(step,EidolithInteropState.FAILED,
                EidolithInteropExplanation.PREVIEW_UNAVAILABLE)
            return false
        } catch(_:RuntimeException) {
            if(!run.cancelled.get()) observer.update(step,EidolithInteropState.FAILED,
                EidolithInteropExplanation.NO_QUALIFIED_IMAGE)
            return false
        }
        if(run.cancelled.get()) return false
        return when(verdict.state) {
            EidolithInteropQualification.State.PASS -> {
                if(verdict.marker.substringBefore(':').substringBefore(' ')!=passMarker || verdict.count!=expectedCount) {
                    observer.update(step,EidolithInteropState.FAILED,EidolithInteropExplanation.NO_QUALIFIED_IMAGE)
                    false
                } else {
                    observer.update(step,EidolithInteropState.PASSED,success,verdict.count)
                    true
                }
            }
            EidolithInteropQualification.State.UNSUPPORTED -> {
                observer.update(step,EidolithInteropState.NOT_SUPPORTED,EidolithInteropExplanation.NO_COMPATIBLE_DEVICE)
                false
            }
            EidolithInteropQualification.State.CANCELLED -> {
                observer.update(step,EidolithInteropState.CANCELLED,EidolithInteropExplanation.INTERRUPTED)
                false
            }
            EidolithInteropQualification.State.FAIL -> {
                observer.update(step,EidolithInteropState.FAILED,EidolithInteropExplanation.NO_QUALIFIED_IMAGE)
                false
            }
        }
    }

    private fun runBenchmark(run:Run,observer:EidolithInteropScreenObserver) {
        observer.benchmarkStarted()
        try {
            val bench=EidolithInteropBenchmark.run(activity.assets,run.surface,{ run.cancelled.get() })
            if(!run.cancelled.get()) observer.benchmarkFinished(bench)
        } catch(_:LinkageError) {
            if(!run.cancelled.get()) observer.benchmarkUnavailable()
        } catch(_:RuntimeException) {
            if(!run.cancelled.get()) observer.benchmarkUnavailable()
        }
    }

    private fun fail(observer:EidolithInteropScreenObserver,reason:EidolithInteropExplanation) {
        observer.update(EidolithInteropCheck.NATIVE_BUFFER,EidolithInteropState.FAILED,reason)
        observer.finished()
    }

    override fun cancel() { assertUi(); active?.cancelled?.set(true) }

    override fun close() {
        assertUi()
        if(closed) return
        closed=true
        cancel()
        // The worker owns native retirement; never interrupt a pending Vulkan operation
        // or release its Java surface while the SDK entry point may still borrow it.
        worker.shutdown()
    }

    override fun onSurfaceTextureAvailable(surface:SurfaceTexture,width:Int,height:Int) {}
    override fun onSurfaceTextureSizeChanged(surface:SurfaceTexture,width:Int,height:Int) {
        val run=active ?: return
        if(run.texture===surface && (run.width!=width || run.height!=height) &&
            !run.cancelled.getAndSet(true)) run.observer.surfaceInterrupted()
    }
    override fun onSurfaceTextureUpdated(surface:SurfaceTexture) {}

    override fun onSurfaceTextureDestroyed(surface:SurfaceTexture):Boolean {
        assertUi()
        val run=active
        if(run==null || run.texture!==surface) return true
        run.ownsDetachedTexture=true
        if(!run.cancelled.getAndSet(true)) run.observer.surfaceInterrupted()
        return false // Worker finalization releases the retained texture on the owner.
    }

    private fun assertUi() { check(Looper.myLooper()==Looper.getMainLooper()) }
}
