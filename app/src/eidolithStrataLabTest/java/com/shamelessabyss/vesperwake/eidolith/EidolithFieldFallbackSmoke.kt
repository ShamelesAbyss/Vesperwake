// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.shamelessabyss.vesperwake.DrawnCanvasRaster
import com.shamelessabyss.vesperwake.DrawnPrisma
import com.shamelessabyss.vesperwake.EidolithFieldChunkFixture
import com.shamelessabyss.vesperwake.EidolithFieldChunkWorkerEndpoint
import com.shamelessabyss.vesperwake.MainActivity
import com.shamelessabyss.vesperwake.PrismaCanvasProof
import com.shamelessabyss.vesperwake.R
import com.shamelessabyss.vesperwake.core.EidolithChunkDelta
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Separate QEMU witness. Its launcher additionally binds this run to a native zero-size diagnosis. */
internal object EidolithFieldFallbackSmoke {
    fun verify(test:Instrumentation):String {
        val ctx=test.targetContext
        check(EidolithFieldChunkFixture.nativeFixture(ctx.packageName))
        fun property(name:String)=ParcelFileDescriptor.AutoCloseInputStream(test.uiAutomation.executeShellCommand("getprop $name"))
            .bufferedReader().use { it.readText().trim() }
        check(Build.SUPPORTED_ABIS.firstOrNull()=="x86_64" &&
            (property("ro.kernel.qemu")=="1" || property("ro.boot.qemu")=="1"))
        val prefs=ctx.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        check(!prefs.contains("active") && checkNotNull(ctx.filesDir.list()).none { name ->
            WorldSlot.entries.any { name.startsWith(it.basename) }
        }) { "Field fallback witness requires fresh disposable application data" }
        val slot=EidolithFieldChunkFixture.SLOT
        val seed=Sandbox.begin(EidolithFieldChunkFixture.SEED).apply { repeat(20) { tick() } }
        val file=ctx.filesDir.resolve(slot.basename)
        Files.write(file.toPath(),seed.encode(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)
        check(prefs.edit().putString("active",slot.name).commit())
        val native=EidolithFieldNativeEndpoint(ctx,artEpoch=1)
        val gpuSeen=AtomicBoolean()
        val warmHits=AtomicInteger()
        val wrapper=object:EidolithFieldChunkWorkerEndpoint {
            override fun begin(scope:Any)=native.begin(scope)
            override fun snapshot(scope:Any)=native.snapshot(scope)
            override fun prepared(scope:Any,delta:EidolithChunkDelta.Plan)=native.prepared(scope,delta)
            override fun failed(scope:Any,failure:Throwable)=native.failed(scope,failure)
            override fun lookup(scope:Any,chunkKey:Long,canonical:IntArray):Bitmap?=native.lookup(scope,chunkKey,canonical)
            override fun terrainDrawn(visibleGpu:Int,gpu:Int,canvasBatches:Int,canvasWarmHits:Int) {
                if(gpu!=0 || visibleGpu!=0) gpuSeen.set(true)
                if(native.lastNativeStatus==-1 && gpu==0 && visibleGpu==0 && canvasBatches>0 && canvasWarmHits>0)
                    warmHits.set(canvasWarmHits)
            }
            override fun retire(scope:Any)=native.retire(scope)
        }
        stage(test,"native-attempt-on-disposable-x86")
        var activity:MainActivity?=null
        onOwner(test) { EidolithFieldChunkFixture.install(ctx.packageName) { wrapper } }
        try {
            val first=open(test,ctx).also { activity=it }
            val firstWorld=visibleView(test,first,"Vesperwake world")
            val firstProof=PrismaCanvasProof()
            onOwner(test) { firstWorld.setTag(R.id.vesper_prisma_proof,firstProof) }
            val initial=await("warm Canvas after real native rejection") {
                check(!gpuSeen.get()) { "Observed native GPU terrain during fallback-only proof" }
                firstProof.get()?.takeIf { native.lastNativeStatus==-1 && warmHits.get()>0 &&
                    it.tick>20 && it.grounded && it.mineMode && !it.contextual &&
                    it.terrainBatches>0 && it.canvasRaster!=null }
            }
            val warmBefore=warmHits.get()
            check(initial.moss==0)
            stage(test,"current-focused-warm-canvas")
            val before=checkNotNull(initial.canvasRaster).invoke()
            val tray=visibleView(test,first,"Vesperwake inventory hotbar")
            val gesture=onOwner(test) {
                val field=Rect()
                val origin=IntArray(2)
                val dock=IntArray(2)
                check(firstWorld.hasWindowFocus() && firstWorld.getLocalVisibleRect(field))
                firstWorld.getLocationOnScreen(origin)
                field.offset(origin[0],origin[1])
                tray.getLocationOnScreen(dock)
                val y=dock[1]-28f
                val radius=minOf(53*firstWorld.resources.displayMetrics.density,
                    firstWorld.width*.14f,(dock[1]-field.top)*.17f,field.bottom-y-2f)
                check(radius>10f && y>field.top+field.height()*.60f && y+radius<field.bottom)
                floatArrayOf(field.left+field.width()*.84f,y,radius)
            }
            val x=gesture[0]; val y=gesture[1]; val targetY=y+gesture[2]
            val down=SystemClock.uptimeMillis()
            fun inject(action:Int,atY:Float) {
                val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,atY,0).apply {
                    source=InputDevice.SOURCE_TOUCHSCREEN
                }
                try { check(test.uiAutomation.injectInputEvent(event,true)) { "Gesture injection rejected: $action" } }
                finally { event.recycle() }
            }
            inject(MotionEvent.ACTION_DOWN,y)
            val mined=try {
                inject(MotionEvent.ACTION_MOVE,targetY)
                await("mined earned moss in the active Canvas world") {
                    firstProof.get()?.takeIf { it.tick>initial.tick && it.terrainEpoch>initial.terrainEpoch &&
                        it.moss>initial.moss && it.canvasRaster!=null }
                }
            } finally {
                inject(MotionEvent.ACTION_UP,targetY)
            }
            val after=checkNotNull(mined.canvasRaster).invoke()
            val hole=checkNotNull(removedMoss(before,after)) { "No actual drawn Moss-to-Air tile change" }
            stage(test,"actual-drawn-moss-to-air")
            retire(test,first)
            activity=null
            val saveFence=CountDownLatch(1)
            first.afterWorldLaneForDebug(Runnable { saveFence.countDown() })
            check(saveFence.await(6,TimeUnit.SECONDS)) { "WorldLane did not acknowledge paused save" }
            val saved=await("durable seed-8 save after real mine") {
                runCatching {
                    check(file.length() in 1L..Sandbox.MAX_SAVE_LENGTH.toLong())
                    Sandbox.decode(file.readBytes())
                }.getOrNull()?.takeIf {
                    it.seed==seed.seed && it.clockTicks>=mined.tick && it.count(Tile.MOSS)>=mined.moss &&
                        it.tile(hole.first,hole.second)==Tile.AIR
                }
            }
            check(prefs.getString("active",null)==slot.name)
            stage(test,"synthetic-save-retained-mined-tile")
            warmHits.set(0)
            val reopened=open(test,ctx).also { activity=it }
            check(reopened!==first)
            val reopenedWorld=visibleView(test,reopened,"Vesperwake world")
            val reopenedProof=PrismaCanvasProof()
            onOwner(test) { reopenedWorld.setTag(R.id.vesper_prisma_proof,reopenedProof) }
            await("focused reopened warm Canvas with earned stock and same hole") {
                check(!gpuSeen.get() && native.lastNativeStatus==-1)
                reopenedProof.get()?.takeIf { d ->
                    d.tick>=saved.clockTicks && d.moss==saved.count(Tile.MOSS) && warmHits.get()>0 &&
                        d.terrainBatches>0 && d.canvasRaster?.invoke()?.at(hole.first,hole.second)==Tile.AIR.ordinal
                }
            }
            stage(test,"reopened-warm-canvas-exact-synthetic-slot")
            return "EIDOLITH_LIVE_FIELD_CANVAS_FALLBACK_PASS: seed=8; nativeDraws=0; warmBefore=$warmBefore; minedMoss=${saved.count(Tile.MOSS)}; warmReopened=${warmHits.get()}"
        } finally {
            onOwner(test) {
                native.close()
                activity?.finish()
                EidolithFieldChunkFixture.remove()
            }
        }
    }

    private fun stage(test:Instrumentation,value:String) {
        test.sendStatus(1,Bundle().apply { putString("stage","eidolith-field-fallback-$value") })
    }

    private fun open(test:Instrumentation,ctx:Context) = test.startActivitySync(
        Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
    ) as MainActivity

    private fun visibleView(test:Instrumentation,activity:MainActivity,prefix:String):View = await("focused $prefix",8_000) {
        onOwner(test) {
            if(!activity.hasWindowFocus()) null else {
                val q=ArrayDeque<View>()
                q.add(activity.window.decorView)
                repeat(384) {
                    val v=q.removeFirstOrNull() ?: return@onOwner null
                    if(v.isShown && v.isAttachedToWindow && v.isLaidOut &&
                        v.contentDescription?.toString()?.startsWith(prefix)==true) return@onOwner v
                    if(v is ViewGroup) for(i in 0 until v.childCount) q.add(v.getChildAt(i))
                }
                null
            }
        }
    }

    private fun retire(test:Instrumentation,activity:MainActivity) {
        val decor=onOwner(test) { activity.window.decorView.also { activity.finish() } }
        await("prior focused window retired",5_000) {
            onOwner(test) { if(activity.isDestroyed && !decor.isAttachedToWindow) Unit else null }
        }
    }

    private fun DrawnCanvasRaster.at(x:Int,y:Int):Int? {
        val col=x-left; val row=y-top
        return if(col in 0 until cols && row in 0 until rows) tiles[row*cols+col] else null
    }

    private fun removedMoss(before:DrawnCanvasRaster,after:DrawnCanvasRaster):Pair<Int,Int>? {
        for (r in 0 until before.rows) for (c in 0 until before.cols) {
            val x=before.left+c; val y=before.top+r
            if(before.tiles[r*before.cols+c]==Tile.MOSS.ordinal && after.at(x,y)==Tile.AIR.ordinal)
                return x to y
        }
        return null
    }

    private fun <T:Any> await(why:String,ms:Long=16_000,read:()->T?):T {
        val deadline=SystemClock.elapsedRealtime()+ms
        do {
            read()?.let { return it }
            SystemClock.sleep(40)
        } while(SystemClock.elapsedRealtime()<deadline)
        error("No Field fallback proof: $why")
    }

    private fun <T> onOwner(test:Instrumentation,action:()->T):T {
        val result=AtomicReference<Result<T>>()
        test.runOnMainSync { result.set(runCatching(action)) }
        return checkNotNull(result.get()).getOrThrow()
    }
}
