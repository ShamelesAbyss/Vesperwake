// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.app.Activity
import android.app.Application
import android.content.pm.ActivityInfo
import com.shamelessabyss.vesperwake.BuildConfig
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Same actual-game workload in two clean x86 runs. The host must prove export-mode native route separately. */
internal object EidolithGameParitySmoke {
    fun verify(test:Instrumentation,export:Boolean):String {
        val ctx=test.targetContext
        check(BuildConfig.DEBUG && BuildConfig.EIDOLITH_FIELD_TERRAIN &&
            EidolithFieldChunkFixture.nativeFixture(ctx.packageName))
        fun property(name:String)=ParcelFileDescriptor.AutoCloseInputStream(test.uiAutomation.executeShellCommand("getprop $name"))
            .bufferedReader().use { it.readText().trim() }
        check(Build.SUPPORTED_ABIS.firstOrNull()=="x86_64" &&
            (property("ro.kernel.qemu")=="1" || property("ro.boot.qemu")=="1"))
        val prefs=ctx.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        check(!prefs.contains("active") && checkNotNull(ctx.filesDir.list()).none { name ->
            WorldSlot.entries.any { name.startsWith(it.basename) }
        }) { "Game parity witness requires fresh disposable application data" }
        val slot=EidolithFieldChunkFixture.SLOT
        val seed=Sandbox.begin(EidolithFieldChunkFixture.SEED).apply { repeat(20) { tick() } }
        val file=ctx.filesDir.resolve(slot.basename)
        Files.write(file.toPath(),seed.encode(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)
        check(prefs.edit().putString("active",slot.name).commit())
        val native=if(export) EidolithFieldNativeEndpoint(ctx,artEpoch=1) else null
        var canvasScope:Any?=null // UI thread only
        val nativeDraws=AtomicInteger()
        val warmHits=AtomicInteger()
        val wrapper=object:EidolithFieldChunkWorkerEndpoint {
            override fun begin(scope:Any) {
                canvasScope=scope
                native?.begin(scope)
            }
            override fun begin(scope:Any,worldDomain:Any) {
                canvasScope=scope
                native?.begin(scope,worldDomain)
            }
            override fun snapshot(scope:Any):EidolithFieldChunkWorkerEndpoint.Snapshot {
                check(canvasScope===scope)
                return native?.snapshot(scope) ?: EidolithChunkDelta.Known(scope,emptyMap()).let {
                    EidolithFieldChunkWorkerEndpoint.Snapshot(it,it,0)
                }
            }
            override fun prepared(scope:Any,delta:EidolithChunkDelta.Plan) { native?.prepared(scope,delta) }
            override fun failed(scope:Any,failure:Throwable) { native?.failed(scope,failure) }
            override fun lookup(scope:Any,chunkKey:Long,canonical:IntArray):Bitmap? =
                native?.lookup(scope,chunkKey,canonical)
            override fun terrainDrawn(visibleGpu:Int,gpu:Int,canvasBatches:Int,canvasWarmHits:Int) {
                if(visibleGpu>0 && gpu>=visibleGpu) nativeDraws.incrementAndGet()
                if(!export && gpu==0 && visibleGpu==0 && canvasBatches>0 && canvasWarmHits>0) warmHits.incrementAndGet()
            }
            override fun retire(scope:Any) {
                native?.retire(scope)
                if(canvasScope===scope) canvasScope=null
            }
        }
        fun observations()=if(export) nativeDraws.get() else warmHits.get().also { check(nativeDraws.get()==0) }
        stage(test,if(export) "export-preflight" else "canvas-control-preflight")
        var activity:MainActivity?=null
        var anchor:Activity?=null
        val stopped=CountDownLatch(1)
        var watched:MainActivity?=null // Main only.
        val coverCreated=CountDownLatch(1)
        val activeCover=AtomicReference<Activity>()
        var expectCover=false // Main only; distinguish the foreground cover from the predecessor.
        val lifecycle=object:Application.ActivityLifecycleCallbacks {
            override fun onActivityStopped(a:Activity) { if(a===watched) stopped.countDown() }
            override fun onActivityCreated(a:Activity,saved:Bundle?) {
                if(expectCover && a is EidolithParityCoverActivity) {
                    activeCover.set(a)
                    coverCreated.countDown()
                }
            }
            override fun onActivityStarted(a:Activity) = Unit
            override fun onActivityResumed(a:Activity) = Unit
            override fun onActivityPaused(a:Activity) = Unit
            override fun onActivitySaveInstanceState(a:Activity,out:Bundle) = Unit
            override fun onActivityDestroyed(a:Activity) = Unit
        }
        val app=ctx.applicationContext as Application
        onOwner(test) {
            EidolithFieldChunkFixture.install(ctx.packageName) { wrapper }
            app.registerActivityLifecycleCallbacks(lifecycle)
        }
        try {
            // Keep a normal opaque predecessor behind MainActivity. Finishing Main must not
            // turn the QEMU launcher into a dependency of the durable reopen witness.
            stage(test,"opening-test-predecessor")
            val root=test.startActivitySync(Intent(ctx,EidolithParityCoverActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            anchor=root
            await("focused private test predecessor") { onOwner(test) { Unit.takeIf { root.hasWindowFocus() } } }
            stage(test,"opening-game")
            val first=open(test,ctx).also { activity=it }
            onOwner(test) { watched=first }
            val firstWorld=visibleView(test,first,"Vesperwake world")
            val firstProof=PrismaCanvasProof()
            onOwner(test) { firstWorld.setTag(R.id.vesper_prisma_proof,firstProof) }
            val firstScope=observations()
            stage(test,"waiting-current-backend")
            val initial=await("focused grounded seed and a fresh draw of the requested backend") {
                firstProof.get()?.takeIf { observations()>firstScope && it.tick>20 && it.grounded &&
                    it.mineMode && !it.contextual && it.canvasRaster!=null }
            }
            check(initial.moss==0)
            stage(test,"focused-baseline")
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
            stage(test,"injecting-mine-touch")
            inject(MotionEvent.ACTION_DOWN,y)
            val mined=try {
                inject(MotionEvent.ACTION_MOVE,targetY)
                await("mined one Moss using actual touchscreen input") {
                    firstProof.get()?.takeIf { it.tick>initial.tick && it.terrainEpoch>initial.terrainEpoch &&
                        it.moss==initial.moss+1 && it.canvasRaster!=null }
                }
            } finally {
                inject(MotionEvent.ACTION_UP,targetY)
            }
            val after=checkNotNull(mined.canvasRaster).invoke()
            val hole=removedMoss(before,after).single()
            stage(test,"actual-drawn-moss-to-air")
            val firstWidth=onOwner(test) { firstWorld.width }
            val firstHeight=onOwner(test) { firstWorld.height }
            val priorOrientation=onOwner(test) { first.requestedOrientation }
            try {
            stage(test,"waiting-viewport-change")
                val count=observations()
                onOwner(test) {
                    first.requestedOrientation=if(firstWidth>firstHeight)
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
                await("focus and native/control draws after actual viewport change") {
                    onOwner(test) {
                        val flipped=(firstWorld.width>firstWorld.height)!=(firstWidth>firstHeight)
                        Unit.takeIf { first.hasWindowFocus() && flipped && observations()>count &&
                            firstProof.get()?.canvasRaster?.invoke()?.at(hole.first,hole.second)==Tile.AIR.ordinal }
                    }
                }
            } finally { onOwner(test) { first.requestedOrientation=priorOrientation } }
            stage(test,"viewport-change-qualified")
            stage(test,"requesting-background-transition")
            onOwner(test) {
                expectCover=true
                // Start from MainActivity, without NEW_TASK. Android must create a fresh
                // cover on top; using NEW_TASK could reuse the opaque task predecessor.
                first.startActivity(Intent(first,EidolithParityCoverActivity::class.java))
            }
            check(coverCreated.await(8,TimeUnit.SECONDS)) { "No new lifecycle cover Activity" }
            val background=checkNotNull(activeCover.get())
            check(background!==root)
            try {
                await("ordinary opaque Activity took focus from game") {
                    onOwner(test) { Unit.takeIf { background.hasWindowFocus() && !first.hasWindowFocus() } }
                }
                check(stopped.await(8,TimeUnit.SECONDS)) { "MainActivity never reached onStop" }
            } finally { onOwner(test) { background.finish() } }
            stage(test,"waiting-resumed-backend")
            val beforeResume=observations()
            try {
                await("game resumed with same mined hole and earned Moss") {
                    onOwner(test) {
                        val proof=firstProof.get()
                        Unit.takeIf { first.hasWindowFocus() && observations()>beforeResume && proof?.moss==mined.moss &&
                            proof.canvasRaster?.invoke()?.at(hole.first,hole.second)==Tile.AIR.ordinal }
                    }
                }
            } catch (failure:IllegalStateException) {
                // Failure diagnostics only. The original predicate and deadline above remain unchanged.
                runCatching {
                    val snapshot=AtomicReference<String>()
                    val ready=CountDownLatch(1)
                    Handler(Looper.getMainLooper()).post {
                      try {
                        val proof=firstProof.get()
                        val raster=proof?.canvasRaster?.invoke()
                        val actual=raster?.at(hole.first,hole.second)
                        val tile=when {
                            raster==null -> "missing_frame"
                            actual==null -> "outside_crop"
                            actual==Tile.AIR.ordinal -> "air"
                            else -> "not_air"
                        }
                        fun n(value:Boolean)=if(value) 1 else 0
                        snapshot.set("focus=${n(first.hasWindowFocus())} backend_draw=${n(observations()>beforeResume)} " +
                            "raster=${n(raster!=null)} stock=${n(proof?.moss==mined.moss)} tile=$tile")
                      } catch(_:IllegalStateException) {
                        // No evidence if any focus/observer invariant stopped holding.
                      } finally { ready.countDown() }
                    }
                    ready.await(500,TimeUnit.MILLISECONDS)
                    val focus=snapshot.get() ?: "unobserved"
                    val endpoint=native?.resumeFacts() ?: "scope=0 disabled=0 life_budget=0 last_native=0 last_close=0"
                    test.sendStatus(1,Bundle().apply { putString("resume","$focus $endpoint") })
                }
                throw failure
            }
            stage(test,"background-resume-qualified")
            stage(test,"closing-and-committing-save")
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
                    it.seed==seed.seed && it.clockTicks>=mined.tick && it.count(Tile.MOSS)==mined.moss &&
                        it.tile(hole.first,hole.second)==Tile.AIR
                }
            }
            check(prefs.getString("active",null)==slot.name)
            stage(test,"synthetic-save-retained-mined-tile")
            val beforeReopen=observations()
            stage(test,"opening-saved-game")
            val reopened=open(test,ctx).also { activity=it }
            check(reopened!==first)
            val reopenedWorld=visibleView(test,reopened,"Vesperwake world")
            val reopenedProof=PrismaCanvasProof()
            onOwner(test) { reopenedWorld.setTag(R.id.vesper_prisma_proof,reopenedProof) }
            stage(test,"waiting-reopened-backend")
            await("reopened with requested backend, matching inventory and matching exact hole") {
                reopenedProof.get()?.takeIf { d ->
                    d.tick>=saved.clockTicks && d.moss==saved.count(Tile.MOSS) && observations()>beforeReopen &&
                        d.canvasRaster?.invoke()?.at(hole.first,hole.second)==Tile.AIR.ordinal
                }
            }
            check(prefs.getString("active",null)==slot.name)
            val mode=if(export) "export" else "canvas"
            val stock=listOf(Tile.MOSS,Tile.EARTH,Tile.STONE,Tile.LUMEN).joinToString(",") { saved.count(it).toString() }
            stage(test,"complete")
            return "EIDOLITH_GAME_PARITY_PASS: mode=$mode seed=${seed.seed} hole=${hole.first},${hole.second} stock=$stock backendDraws=${observations()} viewport=passed resume=passed reopen=passed"
        } finally {
            onOwner(test) {
                try { native?.close() } finally {
                    try { activity?.finish(); anchor?.finish() } finally {
                        app.unregisterActivityLifecycleCallbacks(lifecycle)
                        EidolithFieldChunkFixture.remove()
                    }
                }
            }
        }
    }

    private fun stage(test:Instrumentation,value:String) {
        test.sendStatus(1,Bundle().apply { putString("stage","eidolith-game-parity-$value") })
    }

    private fun open(test:Instrumentation,ctx:Context) = test.startActivitySync(
        Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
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

    private fun removedMoss(before:DrawnCanvasRaster,after:DrawnCanvasRaster):List<Pair<Int,Int>> = buildList {
        for (r in 0 until before.rows) for (c in 0 until before.cols) {
            val x=before.left+c; val y=before.top+r
            if(before.tiles[r*before.cols+c]==Tile.MOSS.ordinal && after.at(x,y)==Tile.AIR.ordinal)
                add(x to y)
        }
    }

    private fun <T:Any> await(why:String,ms:Long=16_000,read:()->T?):T {
        val deadline=SystemClock.elapsedRealtime()+ms
        do {
            read()?.let { return it }
            SystemClock.sleep(40)
        } while(SystemClock.elapsedRealtime()<deadline)
        error("No actual-game parity proof: $why")
    }

    private fun <T> onOwner(test:Instrumentation,action:()->T):T {
        val result=AtomicReference<Result<T>>()
        test.runOnMainSync { result.set(runCatching(action)) }
        return checkNotNull(result.get()).getOrThrow()
    }
}
