// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Qualification only. All receipt/controller state lives on Android's owner thread. */
internal class EidolithSameChunkHwui {
    private enum class Phase { CANVAS_BEFORE, NATIVE, CANVAS_AFTER, DONE }
    private class Draw(val serial:Long,val scope:Any,val key:Long,val ids:IntArray,val dst:Rect,
                       val clip:Rect,val x:Int,val y:Int,val native:Boolean) {
        fun sameContent(other:Draw)=scope===other.scope && key==other.key && ids.contentEquals(other.ids) &&
            dst==other.dst && clip==other.clip && x==other.x && y==other.y
        fun crop():Rect=Rect(dst).apply { check(intersect(clip)); offset(x,y) }
    }
    private class Sample(val draw:Draw,val pixels:IntArray)
    private var phase=Phase.CANVAS_BEFORE
    private var readyScope:Any?=null
    private val ready=LinkedHashSet<Long>()
    private var chosen:Draw?=null
    private var latest:Draw?=null
    private var serial=0L

    fun lookup(scope:Any,key:Long,ids:IntArray,bitmap:Bitmap?):Bitmap? {
        if(phase==Phase.DONE) return bitmap
        if(bitmap==null) return null
        if(readyScope!==scope) {
            readyScope=scope
            ready.clear()
        }
        if(ready.size<32) ready.add(key)
        val target=chosen
        return bitmap.takeIf { phase==Phase.NATIVE && target!=null && target.scope===scope &&
            target.key==key && target.ids.contentEquals(ids) }
    }

    fun receipt(scope:Any,key:Long,ids:IntArray,dst:Rect,clip:Rect,x:Int,y:Int,native:Boolean) {
        if(phase==Phase.DONE || native!=(phase==Phase.NATIVE)) return
        val target=chosen
        if(target==null) {
            if(native || readyScope!==scope || key !in ready || ids.none { it==-1 } || ids.none { it>=0 }) return
            // Require a genuine interior transparent AIR slot as well as the native opaque-interior gate.
            val crop=Rect(dst)
            if(!crop.intersect(clip) || airSamples(ids,dst,crop).isEmpty()) return
            chosen=Draw(++serial,scope,key,ids.copyOf(),Rect(dst),Rect(clip),x,y,false)
            latest=chosen
            return
        }
        if(target.scope!==scope || target.key!=key || !target.ids.contentEquals(ids) ||
            target.dst!=dst || target.clip!=clip || target.x!=x || target.y!=y) return
        latest=Draw(++serial,scope,key,target.ids,target.dst,target.clip,x,y,native)
    }

    fun qualify(test:Instrumentation,window:Window):String {
        check(Build.VERSION.SDK_INT>=29)
        val a=capture(test,window,Phase.CANVAS_BEFORE)
        val b=capture(test,window,Phase.NATIVE)
        val c=capture(test,window,Phase.CANVAS_AFTER)
        check(a.draw.sameContent(b.draw) && a.draw.sameContent(c.draw) &&
            !a.draw.native && b.draw.native && !c.draw.native)
        check(a.pixels.contentEquals(c.pixels)) { "Same-chunk warm Canvas control moved or changed" }
        check(a.pixels.contentEquals(b.pixels)) { "Committed native HWUI pixels differ from the exact warm Canvas chunk" }
        val local=Rect(a.draw.dst).apply { check(intersect(a.draw.clip)) }
        val air=airSamples(a.draw.ids,a.draw.dst,local)
        check(air.any { p -> (a.pixels[(p.second-local.top)*local.width()+p.first-local.left] and 0xffffff)!=0 }) {
            "No nonblack composited background witnessed through the transparent AIR slots"
        }
        onOwner(test) { phase=Phase.DONE }
        return "EIDOLITH_LIVE_FIELD_HWUI_PARITY_PASS: key=${a.draw.key}; pixels=${a.pixels.size}; exact warm Canvas/native/warm Canvas"
    }

    private fun capture(test:Instrumentation,window:Window,requested:Phase):Sample {
        onOwner(test) { phase=requested }
        val deadline=SystemClock.uptimeMillis()+10_000
        while(SystemClock.uptimeMillis()<deadline) {
            val done=CountDownLatch(1)
            val result=AtomicReference<Result<Sample?>?>()
            val callback=onOwner(test) {
                val decor=window.decorView
                if(!decor.hasWindowFocus() || !decor.isHardwareAccelerated) return@onOwner null
                val field=fieldView(decor) ?: return@onOwner null
                val prev=latest?.serial
                Runnable {
                    val draw=latest
                    if(draw==null || draw.serial==prev || draw.native!=(requested==Phase.NATIVE) || !decor.hasWindowFocus()) {
                        result.set(Result.success(null)); done.countDown()
                    } else try {
                        val rect=draw.crop()
                        check(rect.left>=0 && rect.top>=0 && rect.right<=decor.width && rect.bottom<=decor.height)
                        val bitmap=Bitmap.createBitmap(rect.width(),rect.height(),Bitmap.Config.ARGB_8888)
                        try {
                            PixelCopy.request(window,rect,bitmap,{ status ->
                                try { result.set(runCatching {
                                    check(status==PixelCopy.SUCCESS && decor.hasWindowFocus())
                                    val current=checkNotNull(latest)
                                    check(current.sameContent(draw) && current.native==draw.native)
                                    val pixels=IntArray(bitmap.width*bitmap.height)
                                    bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                                    Sample(draw,pixels)
                                }) } finally { bitmap.recycle(); done.countDown() }
                            },Handler(Looper.getMainLooper()))
                        } catch(failure:Throwable) { bitmap.recycle(); throw failure }
                    } catch(failure:Throwable) { result.set(Result.failure(failure)); done.countDown() }
                }.also {
                    decor.viewTreeObserver.registerFrameCommitCallback(it)
                    field.invalidate()
                }
            }
            if(callback==null) { SystemClock.sleep(30); continue }
            if(!done.await(3,TimeUnit.SECONDS)) {
                onOwner(test) { window.decorView.viewTreeObserver.unregisterFrameCommitCallback(callback) }
                error("No committed focused game frame or PixelCopy result for $requested")
            }
            checkNotNull(result.get()).getOrThrow()?.let { return it }
        }
        error("No same-scope, same-key opaque chunk receipt for $requested")
    }

    private fun fieldView(root:View):View? {
        if(root.isShown && root.contentDescription?.startsWith("Vesperwake world")==true) return root
        if(root is ViewGroup) for(i in 0 until root.childCount) fieldView(root.getChildAt(i))?.let { return it }
        return null
    }

    private fun airSamples(ids:IntArray,dst:Rect,crop:Rect):List<Pair<Int,Int>> {
        val px=dst.width()/8.0
        val py=dst.height()/8.0
        return ids.indices.filter { ids[it]==-1 }.mapNotNull {
            val x=(dst.left+(it%8+.5)*px).toInt()
            val y=(dst.top+(it/8+.5)*py).toInt()
            if(crop.contains(x,y)) x to y else null
        }
    }

    private fun <T> onOwner(test:Instrumentation,action:()->T):T {
        val observed=AtomicReference<Result<T>>()
        test.runOnMainSync { observed.set(runCatching(action)) }
        return checkNotNull(observed.get()).getOrThrow()
    }
}
