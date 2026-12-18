// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.Window
import com.shamelessabyss.vesperwake.EidolithWindowProofScene
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Test-only same-chunk evidence. Never selects or enables a renderer in stock gameplay. */
internal object StrictChunkWindowWitness {
    enum class Route { WARM_CANVAS, OFFSCREEN_EXPORT }
    data class Bounds(val l:Int,val t:Int,val r:Int,val b:Int) {
        fun rect()=Rect(l,t,r,b)
        fun width()=r-l
        fun height()=b-t
        init { require(l<r && t<b && r.toLong()-l<=16384 && b.toLong()-t<=16384) }
    }
    class Receipt(
        val drawOrdinal:Long,
        // Monotonically incremented by the test adapter on any intervening absent,
        // mixed, wrong-route or invalid receipt for the selected chunk/scope.
        val continuity:Long,
        val ownerScope:Any,
        val surfaceScope:Any,
        val worldIdentity:Any,
        val chunkKey:Long,
        descriptor:IntArray,
        val bankSha256:String,
        val destination:Bounds,
        val clip:Bounds,
        val windowX:Int,
        val windowY:Int,
        val route:Route,
        val exportCompleted:Boolean
    ) {
        private val ids=descriptor.copyOf()
        init {
            require(drawOrdinal>=0 && continuity>=0 && ids.size==64)
            require(ids.all { it>=-1 } && ids.any { it==-1 } && ids.any { it>=0 })
            require(bankSha256.matches(Regex("[0-9a-f]{64}")))
            require(exportCompleted==(route==Route.OFFSCREEN_EXPORT))
        }
        fun sameSubject(other:Receipt)=ownerScope===other.ownerScope &&
            surfaceScope===other.surfaceScope && worldIdentity===other.worldIdentity &&
            chunkKey==other.chunkKey && bankSha256==other.bankSha256 && ids.contentEquals(other.ids) &&
            destination==other.destination && clip==other.clip && windowX==other.windowX && windowY==other.windowY

        fun sameContinuity(other:Receipt)=sameSubject(other) && continuity==other.continuity && route==other.route
        fun crop():Bounds=Bounds(
            Math.addExact(maxOf(destination.l,clip.l),windowX),
            Math.addExact(maxOf(destination.t,clip.t),windowY),
            Math.addExact(minOf(destination.r,clip.r),windowX),
            Math.addExact(minOf(destination.b,clip.b),windowY))
        fun hasSampledAirAndSolid(pixels:IntArray):Boolean {
            val r=crop()
            val d=destination
            val pitchX=d.width()/8.0
            val pitchY=d.height()/8.0
            // Avoid any edge interpolation or composition claim when a tile has
            // no reproducible interior sample on this actual hardware-like raster.
            if(pitchX<4 || pitchY<4) return false
            var air=false
            var solid=false
            val observedAir=mutableSetOf<Int>()
            val observedSolid=mutableSetOf<Int>()
            for(i in ids.indices) {
                val x=(d.l+(i%8+.5)*pitchX).toInt()+windowX
                val y=(d.t+(i/8+.5)*pitchY).toInt()+windowY
                if(x<=r.l || x>=r.r-1 || y<=r.t || y>=r.b-1) continue
                val rgb=pixels[(y-r.t)*r.width()+x-r.l] and 0x00ffffff
                if(ids[i]==-1 && rgb!=0) { air=true; observedAir.add(rgb) }
                if(ids[i]>=0 && rgb!=0) { solid=true; observedSolid.add(rgb) }
            }
            return air && solid && observedAir.any { a -> observedSolid.any { b -> b!=a } }
        }
    }

    /**
     * An isolated fixture adapter supplies existing actual phase selector and completed
     * draw receipts. A successful option request is not a receipt. Every real render
     * which misses/revokes/replaces the selected chunk must invalidate the receipt
     * before the corresponding HWUI callback. Never synthesize from a lookup, export
     * submission, bitmap identity, or aggregate terrain count.
     *
     * Methods are called on Android's UI owner thread. An adapter must distinguish the
     * explicitly specified offscreen Vulkan export from legacy native/checker routes.
     */
    interface Adapter {
        fun selectExplicitly(route:Route):Boolean
        fun committedSubject():Receipt?
    }

    enum class Phase {
        SELECTOR, DEVICE_BUILD, INSTALLED_HASH, FIXTURE_SAVE, ATLAS_REFERENCE, FIXTURE_LAUNCH, FIELD_VIEW, SCENE_LEASE,
        BEFORE_CANVAS_PIXELCOPY, EXPORT_PIXELCOPY, AFTER_CANVAS_PIXELCOPY, SAME_SUBJECT, CANVAS_BOOKENDS,
        EXPORT_ARGB_MISMATCH, AIR_SOLID_REFERENCE, VISIBLE_NATIVE_GATE, WARM_FALLBACK_GATE
    }

    data class Copy(val draw:Receipt,val argb:IntArray)
    fun verifyCopies(before:Copy,native:Copy,after:Copy,phase:((Phase)->Unit)?=null) {
        phase?.invoke(Phase.SAME_SUBJECT)
        check(before.draw.route==Route.WARM_CANVAS && native.draw.route==Route.OFFSCREEN_EXPORT &&
            native.draw.exportCompleted && after.draw.route==Route.WARM_CANVAS)
        check(before.draw.drawOrdinal<native.draw.drawOrdinal && native.draw.drawOrdinal<after.draw.drawOrdinal)
        check(before.draw.sameSubject(native.draw) && before.draw.sameSubject(after.draw)) {
            "World/surface/scope/chunk/bank/descriptor/viewport/clip changed across copies"
        }
        val crop=before.draw.crop()
        val count=crop.width().toLong()*crop.height()
        check(count in 1..262144 && before.argb.size.toLong()==count &&
            native.argb.size==before.argb.size && after.argb.size==before.argb.size)
        phase?.invoke(Phase.CANVAS_BOOKENDS)
        check(before.argb.contentEquals(after.argb)) { "Warm Canvas bookends differ; render scene drifted" }
        phase?.invoke(Phase.EXPORT_ARGB_MISMATCH)
        check(before.argb.contentEquals(native.argb)) { "Offscreen export differs from exact composed Canvas Window pixels" }
        phase?.invoke(Phase.AIR_SOLID_REFERENCE)
        check(before.draw.hasSampledAirAndSolid(before.argb)) { "No distinct AIR and solid interior Window evidence" }
    }

    /** Disposable QEMU test caller validates its own exact ABI/package/revision before constructing the adapter. */
    fun qualify(test:Instrumentation,window:Window,field:View,adapter:Adapter,phase:((Phase)->Unit)?=null):String {
        check(Build.VERSION.SDK_INT>=29)
        phase?.invoke(Phase.SCENE_LEASE)
        val scene=field as? EidolithWindowProofScene ?: error("Fixture Field has no render lease")
        val until=android.os.SystemClock.elapsedRealtime()+3_000
        while(!onOwner(test) { scene.beginWindowProofScene() }) {
            check(android.os.SystemClock.elapsedRealtime()<until) { "No eligible render snapshot" }
            android.os.SystemClock.sleep(40)
        }
        try {
            phase?.invoke(Phase.BEFORE_CANVAS_PIXELCOPY)
            val before=capture(test,window,field,adapter,Route.WARM_CANVAS)
            phase?.invoke(Phase.EXPORT_PIXELCOPY)
            val native=capture(test,window,field,adapter,Route.OFFSCREEN_EXPORT)
            phase?.invoke(Phase.AFTER_CANVAS_PIXELCOPY)
            val after=capture(test,window,field,adapter,Route.WARM_CANVAS)
            verifyCopies(before,native,after,phase)
            return "EIDOLITH_FIELD_OFFSCREEN_EXPORT_WINDOW_PARITY_PASS pixels=${before.argb.size} scope=single-live-chunk-hosted-not-panel"
        } finally {
            onOwner(test) { scene.endWindowProofScene() }
        }
    }

    private fun capture(test:Instrumentation,window:Window,field:View,adapter:Adapter,route:Route):Copy {
        onOwner(test) { check(adapter.selectExplicitly(route)) { "Explicit selection unavailable: $route" } }
        val expires=android.os.SystemClock.elapsedRealtime()+10_000
        while(android.os.SystemClock.elapsedRealtime()<expires) {
            val done=CountDownLatch(1)
            val result=AtomicReference<Result<Copy?>?>()
            val callback=onOwner(test) {
                val decor=window.decorView
                if(!eligible(decor,field)) return@onOwner null
                val previous=adapter.committedSubject()?.drawOrdinal ?: -1L
                val size=decor.width to decor.height
                Runnable {
                    try {
                        val draw=adapter.committedSubject()
                        if(draw==null || draw.drawOrdinal<=previous || draw.route!=route ||
                            !eligible(decor,field) || size!=(decor.width to decor.height)) {
                            result.set(Result.success(null))
                            done.countDown()
                            return@Runnable
                        }
                        val r=draw.crop()
                        check(r.l>=0 && r.t>=0 && r.r<=size.first && r.b<=size.second &&
                            r.width().toLong()*r.height() in 1..262144)
                        val bitmap=Bitmap.createBitmap(r.width(),r.height(),Bitmap.Config.ARGB_8888)
                        try {
                            PixelCopy.request(window,r.rect(),bitmap,{ status ->
                                try {
                                    result.set(runCatching {
                                        check(status==PixelCopy.SUCCESS && eligible(decor,field) &&
                                            size==(decor.width to decor.height)) { "Window changed or copy failed: $status" }
                                        val latest=checkNotNull(adapter.committedSubject())
                                        check(latest.drawOrdinal>=draw.drawOrdinal && latest.sameContinuity(draw)) {
                                            "Selected receipt was invalidated while Window pixels were copied"
                                        }
                                        val pixels=IntArray(bitmap.width*bitmap.height)
                                        bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                                        Copy(draw,pixels)
                                    })
                                } finally { bitmap.recycle(); done.countDown() }
                            },Handler(Looper.getMainLooper()))
                        } catch(failure:Exception) { bitmap.recycle(); throw failure }
                    } catch(failure:Exception) {
                        result.set(Result.failure(failure))
                        done.countDown()
                    }
                }.also { decor.viewTreeObserver.registerFrameCommitCallback(it); field.invalidate() }
            }
            if(callback==null) { android.os.SystemClock.sleep(40); continue }
            if(!done.await(2500,TimeUnit.MILLISECONDS)) {
                onOwner(test) {
                    val observer=window.decorView.viewTreeObserver
                    if(observer.isAlive) observer.unregisterFrameCommitCallback(callback)
                }
                error("No focused committed Window PixelCopy for $route")
            }
            checkNotNull(result.get()).getOrThrow()?.let { return it }
            android.os.SystemClock.sleep(40)
        }
        error("No new exact live receipt for $route")
    }

    private fun eligible(decor:View,field:View)=decor.hasWindowFocus() && decor.isHardwareAccelerated &&
        field.hasWindowFocus() && field.isHardwareAccelerated && field.isAttachedToWindow &&
        field.isShown && field.windowToken!=null && field.windowToken==decor.windowToken &&
        (field as? EidolithWindowProofScene)?.hasWindowProofScene()==true
    private fun <T> onOwner(test:Instrumentation,call:()->T):T {
        val result=AtomicReference<Result<T>?>()
        test.runOnMainSync { result.set(runCatching(call)) }
        return checkNotNull(result.get()).getOrThrow()
    }
}
