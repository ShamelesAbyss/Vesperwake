package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import com.shamelessabyss.vesperwake.core.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.CRC32
import kotlin.math.*

/** Android instrumentation scenario; real composed window, not software-generated test art. */
internal fun Instrumentation.qualifySteppePixels() {
    val source=Sandbox.begin(0).encode()
    val header=ByteBuffer.wrap(source).putDouble(16,133.5).putDouble(24,3.28)
    header.putInt(source.size-4,CRC32().apply { update(source,0,source.size-4) }.value.toInt())
    val world=Sandbox.decode(source)
    val slot=WorldSlot.TWO
    val store=File(targetContext.filesDir,slot.basename)
    val pref=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
    check(WorldSlot.entries.none { File(targetContext.filesDir,it.basename).exists() } &&
        !pref.contains("active") && header.getInt(57)==0) {
        "Steppe capture requires a freshly installed disposable emulator application ID; no existing world was touched."
    }
    val terrain=checkNotNull(StrataWindow().sample(world,130,10))
    fun variant(x:Int):Int=SteppeSurface.variant(x,4,terrain.elevation(x-terrain.first),
        world.tile(x,4)==Tile.MOSS,world.tile(x,3)==Tile.AIR)
    check(variant(131)==1 && variant(132)==-1 && variant(138)==0)
    FileChannel.open(store.toPath(),CREATE_NEW,WRITE).use { out ->
        val encoded=ByteBuffer.wrap(source)
        while(encoded.hasRemaining()) check(out.write(encoded)>0)
        out.force(true)
    }
    check(pref.edit().putString("active",slot.name).commit())
    val resumed=AtomicReference<Activity>()
    val owner=targetContext.applicationContext as Application
    val lifecycle=object:Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(a:Activity,b:android.os.Bundle?) {}
        override fun onActivityStarted(a:Activity) {}
        override fun onActivityResumed(a:Activity) { if(a is MainActivity) resumed.set(a) }
        override fun onActivityPaused(a:Activity) { resumed.compareAndSet(a,null) }
        override fun onActivityStopped(a:Activity) {}
        override fun onActivitySaveInstanceState(a:Activity,b:android.os.Bundle) {}
        override fun onActivityDestroyed(a:Activity) {}
    }
    owner.registerActivityLifecycleCallbacks(lifecycle)
    var field:View?=null
    val probe=AtomicReference<SteppeDrawProbe>()
    try {
        runOnMainSync {
            val intent=Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            targetContext.startActivity(intent)
        }
        for(attempt in 0 until 80) {
            runOnMainSync {
                val root=resumed.get()?.window?.decorView
                if(root?.hasWindowFocus()!=true) return@runOnMainSync
                val todo=ArrayDeque<View>(); todo.add(root)
                var cap=512
                while(todo.isNotEmpty() && cap-- >0) {
                    val view=todo.removeFirst()
                    if(view.contentDescription?.startsWith("Vesperwake world")==true && view.isShown) {
                        field=view
                        view.setTag(R.id.vesper_steppe_pixel_probe,probe)
                        view.invalidate()
                        break
                    }
                    if(view is ViewGroup) for(i in 0 until view.childCount) todo.add(view.getChildAt(i))
                }
            }
            if(field!=null) break
            SystemClock.sleep(100)
        }
        checkNotNull(field) { "No focused Vesperwake world view" }
        var drawn:SteppeDrawProbe?=null
        for(attempt in 0 until 80) {
            val frame=probe.get()
            if(frame!=null && frame.seen and 1 !=0 && frame.tile>=14f &&
                abs(frame.centerX-133.5)<.04 && abs(frame.centerY-3.28)<.08) { drawn=frame; break }
            SystemClock.sleep(100)
        }
        val frame=checkNotNull(drawn) { "The unmodified Steppe fixture never drew its anchor: ${probe.get()}" }
        val capture=checkNotNull(uiAutomation.takeScreenshot()) { "Android window capture failed" }
        try {
            // Preserve failed assertions as actual evidence, not as pass/fallback substitutions.
            File(targetContext.filesDir,"genesis-steppe-actual.png").outputStream().use {
                check(capture.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            fun count(x:Int):Int {
                val sx=frame.windowX+frame.mx+(x-frame.centerX)*frame.tile
                val sy=frame.windowY+frame.my+(4-frame.centerY)*frame.tile
                val x0=ceil(sx+.16*frame.tile).toInt()
                val x1=floor(sx+.84*frame.tile).toInt()
                val y0=ceil(sy-.47*frame.tile).toInt()
                val y1=floor(sy-.065*frame.tile).toInt()
                check(x0>=0 && x1<capture.width && y0>=0 && y1<capture.height && x0<=x1 && y0<=y1) {
                    "Known Steppe anchor is clipped on this viewport: $x, $frame"
                }
                var samples=0
                for(y in y0..y1) for(px in x0..x1) {
                    val color=capture.getPixel(px,y)
                    val r=color ushr 16 and 255; val g=color ushr 8 and 255; val b=color and 255
                    if((abs(r-60)<=3 && abs(g-103)<=3 && abs(b-112)<=3) ||
                        (abs(r-112)<=3 && abs(g-159)<=3 && abs(b-159)<=3)) samples++
                }
                return samples
            }
            val tuft=count(131); val bare=count(132)
            File(targetContext.filesDir,"genesis-steppe-pixels.txt").writeText("positive131=$tuft negative132=$bare frame=$frame\n")
            check(tuft>=3 && bare==0) { "Actual Steppe pixels mismatch; positive131=$tuft negative132=$bare" }
        } finally { capture.recycle() }
    } finally {
        runOnMainSync { field?.setTag(R.id.vesper_steppe_pixel_probe,null) }
        owner.unregisterActivityLifecycleCallbacks(lifecycle)
    }
}
