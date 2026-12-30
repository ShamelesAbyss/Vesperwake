package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

/** Test APK only: real touches at focused View bounds, visible dialog semantics, and on-disk save. */
class GenesisSmoke : Instrumentation() {
    private var geometry="compact"
    private var scenario="default"
    private var journeyArgs=Bundle()
    private var switchbackEvidence=false
    override fun onCreate(arguments:Bundle?) {
        super.onCreate(arguments)
        geometry=arguments?.getString("geometry") ?: "compact"
        scenario=arguments?.getString("scenario") ?: "default"
        if(scenario=="waterJourney" && arguments!=null) journeyArgs=Bundle(arguments)
        switchbackEvidence=arguments?.getString("switchbackEvidence")=="true"
        start()
    }
    private fun checkpoint(text:String) {
        sendStatus(1, Bundle().apply { putString("stage",text) })
    }
    @Volatile private var resumed:Activity?=null
    @Volatile private var opening:AwakeningActivity?=null
    private val retiredFields=java.util.concurrent.atomic.AtomicInteger()
    private val observer=object:Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(a:Activity,b:Bundle?) {}
        override fun onActivityStarted(a:Activity) {}
        override fun onActivityResumed(a:Activity) {
            if(a is MainActivity) resumed=a
            if(a is AwakeningActivity) opening=a
        }
        override fun onActivityPaused(a:Activity) {
            if(resumed===a) resumed=null
            if(opening===a) opening=null
        }
        override fun onActivityStopped(a:Activity) {}
        override fun onActivitySaveInstanceState(a:Activity,b:Bundle) {}
        override fun onActivityDestroyed(a:Activity) {
            if(resumed===a) resumed=null
            if(a is MainActivity) retiredFields.incrementAndGet()
        }
    }
    private fun launch() {
        resumed=null
        val i=Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        runOnMainSync { targetContext.startActivity(i) }
        repeat(60) {
            if(resumed!=null) return
            SystemClock.sleep(250)
        }
        error("No activity resume callback")
    }
    private fun find(text:String,exact:Boolean=false):AccessibilityNodeInfo? {
        val root=uiAutomation.rootInActiveWindow ?: return null
        if (root.packageName?.toString() != targetContext.packageName) return null
        val queue=ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var steps=0
        while(queue.isNotEmpty() && steps++<512) {
            val n=queue.removeFirst()
            if(n.isVisibleToUser && (if(exact) n.text?.toString()==text
                else n.text?.toString()?.contains(text,ignoreCase=true)==true)) return n
            for(i in 0 until n.childCount.coerceAtMost(64)) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }
    private fun target(text:String):AccessibilityNodeInfo {
        repeat(60) {
            find(text)?.let { return it }
            SystemClock.sleep(200)
        }
        error("No visible control: $text")
    }
    private fun button(label: String): PointF {
        repeat(50) {
            var point: PointF? = null
            runOnMainSync {
                val adornments = resumed?.window?.decorView
                if (adornments != null && adornments.hasWindowFocus()) {
                    val queue = ArrayDeque<View>()
                    queue.add(adornments)
                    var steps = 0
                    while (queue.isNotEmpty() && steps++ < 512) {
                        val v = queue.removeFirst()
                        if (v is Button && (v.text.toString() == label || v.contentDescription?.toString() == label || (label in listOf("Info","Sound") && v.contentDescription?.toString() == "Pause")) && v.isShown && v.isEnabled) {
                            val visible = Rect()
                            if (v.getLocalVisibleRect(visible) && !visible.isEmpty) {
                                val origin = IntArray(2)
                                v.getLocationOnScreen(origin)
                                point = PointF(origin[0]+visible.exactCenterX(), origin[1]+visible.exactCenterY())
                                break
                            }
                        }
                        if (v is ViewGroup) for (n in 0 until v.childCount) queue.add(v.getChildAt(n))
                    }
                }
            }
            point?.let { return it }
            SystemClock.sleep(150)
        }
        val issue=find("World could not be opened") ?: find("Gameplay halted.")
        error("No visible focused button: $label. Active blocker: ${issue?.text ?: "none reported"}")
    }
    private fun openSurvey() {
        touch("Survey")
        if(BuildConfig.RIVER_REPORT)dialogAction("Survey")
    }

    private fun touch(label: String, holdMs: Long = 0) {
        if(label=="Info" || label=="Sound") {
            touch("Pause")
            target("Expedition paused")
            dialogAction(if(label=="Info") "Field diagnostics" else "Audio")
            if(label=="Info") { target("Field diagnostics"); return }
            target("Audio")
            dialogAction("Game sound enabled"); dialogAction("Apply"); button("Jump"); return
        }
        val spot = button(label)
        val now = SystemClock.uptimeMillis()
        fun send(action: Int): Boolean {
            val event = MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,spot.x,spot.y,0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            return try { uiAutomation.injectInputEvent(event,true) } finally { event.recycle() }
        }
        check(send(MotionEvent.ACTION_DOWN)) { "Touch down failed: $label" }
        if (holdMs > 0) SystemClock.sleep(holdMs)
        check(send(MotionEvent.ACTION_UP)) { "Touch up failed: $label" }
    }
    private fun descriptiveView(prefix:String):View {
        repeat(48) {
            var out:View?=null
            runOnMainSync {
                fun find(view:View?):View? {
                    if(view==null) return null
                    if(view.isShown && view.contentDescription?.toString()?.startsWith(prefix)==true) return view
                    if(view is ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
                    return null
                }
                out=find(resumed?.window?.decorView)
            }
            out?.let { return it }
            SystemClock.sleep(150)
        }
        error("No visible View with description: $prefix")
    }
    private class FocusInterruption:Exception("Android changed window focus or geometry mid-gesture")
    private fun witnessThumb(move:Boolean,aim:Boolean,lost:AtomicBoolean) {
        var last=""
        repeat(30) {
            if(lost.get()) throw FocusInterruption()
            var label=""
            val view=descriptiveView("Vesperwake world")
            runOnMainSync { label=view.contentDescription?.toString().orEmpty() }
            if(label.contains("Move active.")==move && label.contains("Aim active.")==aim) return
            last=label
            SystemClock.sleep(70)
        }
        if(lost.get()) throw FocusInterruption()
        error("Expected move=$move aim=$aim, actual description: $last")
    }
    private data class Thumb(val id:Int,val x:Float,val y:Float)
    private data class DockSample(val owner:Activity,val field:View,val tray:View,val surface:Rect,val trayTop:Int)
    private fun waitForStableDock() {
        var prior:DockSample?=null
        var stableFrom=-1L
        var lastState="not sampled"
        repeat(100) {
            var current:DockSample?=null
            runOnMainSync {
                // An initial wide/compact transition can recreate the Activity.
                // Never wait on a cached detached view from the previous window.
                val owner=resumed
                val root=owner?.window?.decorView
                fun find(view:View?,label:String):View? {
                    if(view==null) return null
                    if(view.isAttachedToWindow && view.isShown &&
                        view.contentDescription?.toString()?.startsWith(label)==true) return view
                    if(view is ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i),label)?.let { return it }
                    return null
                }
                val surface=find(root,"Vesperwake world")
                val tray=find(root,inputFloorLabel())
                lastState="activity=${owner?.javaClass?.simpleName}; windowFocus=${root?.hasWindowFocus()}; "+
                    "world=${surface!=null}; tray=${tray!=null}; insets=${surface?.rootWindowInsets}; "+
                    "size=${surface?.width}x${surface?.height}"
                if(owner==null || root?.hasWindowFocus()!=true || surface==null || tray==null ||
                    !surface.hasWindowFocus() || !tray.hasWindowFocus()) return@runOnMainSync
                val pane=Rect(); val loc=IntArray(2)
                if(surface.width<=1 || surface.height<=1 || !surface.getLocalVisibleRect(pane)) return@runOnMainSync
                surface.getLocationOnScreen(loc); pane.offset(loc[0],loc[1])
                tray.getLocationOnScreen(loc)
                lastState+="; visiblePane=$pane; trayTop=${loc[1]}"
                if(loc[1]>pane.top && loc[1]<pane.bottom && surface.rootWindowInsets!=null)
                    current=DockSample(owner,surface,tray,pane,loc[1])
            }
            val now=SystemClock.uptimeMillis()
            if(current==null || current!=prior) stableFrom=now
            else if(now-stableFrom>=1_500) { checkpoint("stable-thumb-dock"); return }
            prior=current
            SystemClock.sleep(70)
        }
        error("No stable focused world and toolbar geometry for touch injection: $lastState; prior=$prior")
    }
    // #166 readiness gate. The main thread may have laid out every toolbar View
    // while the current native surface is still unavailable or the slot failed.
    @Suppress("DEPRECATION")
    private fun inputFloorLabel():String {
        if(!BuildConfig.RIVER_REPORT)return "Vesperwake inventory hotbar"
        // The retained Preview 08 upgrade fixture predates the radial cluster.
        return if(targetContext.packageManager.getPackageInfo(targetContext.packageName,0).versionCode==30013)
            "Jump" else "Ward"
    }
    private fun inputFloor()=descriptiveView(inputFloorLabel())
    private fun waitForVulkanInputWitness() {
        val end=SystemClock.uptimeMillis()+20_000
        var failure="World input view not attached"
        while(SystemClock.uptimeMillis()<end) {
            if(BuildConfig.RIVER_REPORT) {
                val root=uiAutomation.rootInActiveWindow
                if(root!=null && root.packageName?.toString() in setOf("com.android.systemui","android") &&
                    root.findAccessibilityNodeInfosByText("Viewing full screen").isNotEmpty()) {
                    val note=root.findAccessibilityNodeInfosByText("Got it").singleOrNull()
                    if(note?.isVisibleToUser==true && note.text?.toString()=="Got it") {
                        note.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        SystemClock.sleep(250)
                        continue
                    }
                }
            }
            val failed=find("World could not be opened")
            check(failed==null) { "World load failed before input. Check native ABI and save admission." }
            val surface=descriptiveView("Vesperwake world")
            var ready=false
            runOnMainSync {
                val sample=surface.tag as? DoubleArray
                ready=surface.isAttachedToWindow && surface.isShown && surface.hasWindowFocus() &&
                    sample!=null && sample.size>=9 && sample[0]>0.0 && sample[3]>0.0
            }
            val notice=find("Gameplay halted.") ?: find("Restoring display…")
            if(ready && notice==null) {
                checkpoint("vulkan-ready-for-touch-injection")
                return
            }
            failure=notice?.text?.toString() ?: "Waiting for focused Vulkan gameplay proof"
            SystemClock.sleep(100)
        }
        error("No current Vulkan input surface: $failure")
    }
    // The toolbar can be fully laid out beneath the blocking recovery
    // notice on a cold software GPU. A stable dock alone is not input-ready.
    private fun launchFieldFixture() {
        launch()
        waitForVulkanInputWitness()
    }
    private fun dualThumbWalk() {
        repeat(2) { attempt ->
            button("Jump") // fixture must hold real window focus before a touch starts
            waitForStableDock()
            waitForVulkanInputWitness()
            try { dualThumbAttempt(); return }
            catch(failure:FocusInterruption) {
                checkpoint("external-focus-or-layout-interruption-${attempt+1}")
                if(attempt==1) throw failure
            }
        }
    }
    private fun dualThumbAttempt() {
        val rect=Rect()
        val surface=descriptiveView("Vesperwake world")
        runOnMainSync {
            check(surface.isShown && surface.isAttachedToWindow && surface.isLaidOut && surface.getLocalVisibleRect(rect))
            val pixels=IntArray(2); surface.getLocationOnScreen(pixels)
            rect.offset(pixels[0],pixels[1])
        }
        check(rect.width()>=160 && rect.height()>=180)
        if(geometry=="wide") check(rect.width()>rect.height()) { "Expected actual wide Field: $rect" }
        else check(rect.height()>rect.width()) { "Expected actual compact Field: $rect" }
        checkpoint("viewport-$geometry-${rect.width()}x${rect.height()}")
        val w=rect.width().toFloat(); val h=rect.height().toFloat()
        val tray=inputFloor()
        val trayLocation=IntArray(2)
        runOnMainSync { tray.getLocationOnScreen(trayLocation) }
        // The bottom Ward marks the play strip. Jump is now above the radial center.
        // Start on clear field so neither pointer is owned by an action button.
        val y=if(BuildConfig.RIVER_REPORT)rect.top+.665f*h
              else minOf(rect.top+.83f*h,trayLocation[1]-14f)
        check(y>=rect.top+.63f*h) { "Not enough room above the hotbar for independent sticks" }
        val move=Thumb(2,rect.left+.16f*w,y)
        val aim=Thumb(9,rect.left+(if(BuildConfig.RIVER_REPORT).65f else .84f)*w,y)
        val span=minOf(w,h)*.14f
        val stride=move.copy(x=move.x+span)
        val point=aim.copy(y=aim.y+span*.50f,x=aim.x-span*.47f)
        val downAt=SystemClock.uptimeMillis()
        val lost=AtomicBoolean(false)
        val focus=android.view.ViewTreeObserver.OnWindowFocusChangeListener { if(!it) lost.set(true) }
        val moved=View.OnLayoutChangeListener { _,x0,y0,x1,y1,px0,py0,px1,py1 ->
            if(x0!=px0 || y0!=py0 || x1!=px1 || y1!=py1) lost.set(true)
        }
        runOnMainSync {
            check(surface.hasWindowFocus()) { "World lost focus before touch" }
            surface.viewTreeObserver.addOnWindowFocusChangeListener(focus)
            surface.addOnLayoutChangeListener(moved)
            tray.addOnLayoutChangeListener(moved)
        }
        var fingers=arrayOf<Thumb>()
        fun inject(masked:Int,index:Int,vararg points:Thumb) {
            val props=Array(points.size){i->MotionEvent.PointerProperties().apply {
                id=points[i].id; toolType=MotionEvent.TOOL_TYPE_FINGER
            }}
            val coords=Array(points.size){i->MotionEvent.PointerCoords().apply {
                this.x=points[i].x; this.y=points[i].y; this.pressure=1f; this.size=.08f
            }}
            val e=MotionEvent.obtain(downAt,SystemClock.uptimeMillis(),masked or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                points.size,props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
            try { check(uiAutomation.injectInputEvent(e,true)) { "Multitouch injection rejected: $masked/$index" } }
            finally { e.recycle() }
        }
        try {
            inject(MotionEvent.ACTION_DOWN,0,move); fingers=arrayOf(move)
            inject(MotionEvent.ACTION_POINTER_DOWN,1,move,aim); fingers=arrayOf(move,aim)
            inject(MotionEvent.ACTION_MOVE,0,stride,point); fingers=arrayOf(stride,point)
            witnessThumb(move=true,aim=true,lost=lost)
            checkpoint("both-thumbs-active")
            SystemClock.sleep(230)
            checkpoint("dual-stick-capture-before")
            capture("dual-stick.png")
            checkpoint("dual-stick-capture-after")
            witnessThumb(move=true,aim=true,lost=lost)
            SystemClock.sleep(340)
            checkpoint("dual-stick-pointer-up-before")
            inject(MotionEvent.ACTION_POINTER_UP,0,stride,point); fingers=arrayOf(point)
            checkpoint("dual-stick-pointer-up-after")
            witnessThumb(move=false,aim=true,lost=lost)
            checkpoint("aim-retained-after-move-release")
            val turn=point.copy(y=point.y+span*.30f)
            inject(MotionEvent.ACTION_MOVE,0,turn); fingers=arrayOf(turn)
            inject(MotionEvent.ACTION_UP,0,turn); fingers=emptyArray()
            witnessThumb(move=false,aim=false,lost=lost)
        } finally {
            var focused=false
            runOnMainSync { focused=surface.hasWindowFocus() }
            if(fingers.isNotEmpty() && focused) runCatching { inject(MotionEvent.ACTION_CANCEL,0,*fingers) }
            runOnMainSync {
                surface.removeOnLayoutChangeListener(moved)
                tray.removeOnLayoutChangeListener(moved)
                if(surface.viewTreeObserver.isAlive) surface.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
            }
        }
    }

    // Compare the compositor output and the game's SurfaceView on every
    // destination. Keep both images even if the colour assertion fails.
    private fun riverWitness(name:String) {
        fun surface(v:View):android.view.SurfaceView? {
            if(v is android.view.SurfaceView)return v
            if(v is ViewGroup) for(i in 0 until v.childCount)
                surface(v.getChildAt(i))?.let { return it }
            return null
        }
        val memory=android.os.Debug.MemoryInfo()
        android.os.Debug.getMemoryInfo(memory)
        File(targetContext.filesDir,"$name-memory.tsv").writeText(
            "pss_kib\tprivate_dirty_kib\tnative_heap_bytes\n"+
            "${memory.totalPss}\t${memory.totalPrivateDirty}\t${android.os.Debug.getNativeHeapAllocatedSize()}\n")
        val latch=java.util.concurrent.CountDownLatch(1)
        lateinit var buffer:Bitmap
        var status=-1
        runOnMainSync {
            val view=checkNotNull(surface(checkNotNull(resumed).window.decorView))
            check(view.width>0 && view.height>0 && view.holder.surface.isValid)
            buffer=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            android.view.PixelCopy.request(view,buffer,{ result ->
                status=result
                latch.countDown()
            },android.os.Handler(android.os.Looper.getMainLooper()))
        }
        check(latch.await(5,java.util.concurrent.TimeUnit.SECONDS)) { "Timed out copying $name" }
        try {
            check(status==android.view.PixelCopy.SUCCESS) { "PixelCopy $name returned $status" }
            File(targetContext.filesDir,"$name-buffer.png").outputStream().use {
                check(buffer.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            val colors=HashSet<Int>()
            for(y in buffer.height/5 until buffer.height*4/5 step 9)
                for(x in 0 until buffer.width step 9) colors.add(buffer.getPixel(x,y))
            check(colors.size>=24) { "$name Vulkan surface has only ${colors.size} colours" }
        } finally { buffer.recycle() }
    }

    private fun savePng(name:String,image:Bitmap) {
        File(targetContext.filesDir,name).outputStream().use { out ->
            check(image.compress(Bitmap.CompressFormat.PNG,100,out))
        }
    }
    private fun fieldColors(image:Bitmap):Int {
        val colors=HashSet<Int>()
        for(y in image.height/5 until image.height*4/5 step 9)
            for(x in 0 until image.width step 9) {
                colors.add(image.getPixel(x,y))
                if(colors.size>=24)return colors.size
            }
        return colors.size
    }

    private fun capture(name:String) = captureFrame(name,null)

    private fun captureFrame(name:String,openingDeadline:Long?) {
        // A focused window can commit before the decoder presents its first frame.
        // Keep the original launch deadline and inspect the exact image we save.
        var image:Bitmap
        while(true) {
            if(openingDeadline!=null)check(find("Skip cinematic")!=null) { "Lost opening before capture" }
            image=uiAutomation.takeScreenshot() ?: error("Missing $name emulator screenshot")
            if(openingDeadline==null || fieldColors(image)>=24 || SystemClock.uptimeMillis()>=openingDeadline)break
            image.recycle()
            SystemClock.sleep((openingDeadline-SystemClock.uptimeMillis()).coerceIn(0L,80L))
        }
        try {
            savePng(name,image)
            if(name.startsWith("switch-") && "-to-" in name)riverWitness(name.removeSuffix(".png"))
            if(name.startsWith("switch-") || name=="create-opening.png") {
                val colors=fieldColors(image)
                if(colors<24) {
                    // Instrumentation teardown destroys the window. Capture the failing
                    // compositor state now, on the disposable test guest only.
                    for((probe,command) in listOf("window" to "dumpsys window windows",
                        "layers" to "dumpsys SurfaceFlinger --list","power" to "dumpsys power")) {
                        runCatching {
                            val fd=uiAutomation.executeShellCommand(command)
                            android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use {
                                File(targetContext.filesDir,"$name-$probe.txt").writeText(it.readText().take(256000))
                            }
                        }
                    }
                }
                check(colors>=24) { "$name has only $colors colors across the field" }
                if(openingDeadline!=null)check(find("Skip cinematic")!=null) { "Lost opening during capture" }
            }
        } finally { image.recycle() }
    }
    private fun evidenceClock(body:(java.util.concurrent.atomic.AtomicReference<MenuClockObservation>)->Unit) {
        val clock=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        MenuClockProbe.attach(clock)
        try { body(clock) } finally { MenuClockProbe.detach(clock) }
    }

    private fun capturePausedModal(name:String,clock:java.util.concurrent.atomic.AtomicReference<MenuClockObservation>,
                                   vararg labels:String) {
        // One native window must expose every required visible label simultaneously.
        fun witness():Pair<Int,MenuClockObservation>? {
            val before=clock.get()?.takeIf { it.paused } ?: return null
            val root=uiAutomation.rootInActiveWindow ?: return null
            if(root.packageName?.toString()!=targetContext.packageName) return null
            val window=root.windowId
            val pending=labels.toMutableSet()
            val queue=ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var inspected=0
            while(queue.isNotEmpty() && pending.isNotEmpty() && inspected++<512) {
                val item=queue.removeFirst()
                if(item.windowId!=window) continue
                val value=item.text?.toString()
                if(item.isVisibleToUser && value!=null) pending.removeAll { value.contains(it,ignoreCase=true) }
                for(i in 0 until item.childCount.coerceAtMost(64)) item.getChild(i)?.let(queue::add)
            }
            val after=clock.get()
            if(pending.isNotEmpty() || after==null || !after.paused || before.modalRevision!=after.modalRevision ||
                before.tick!=after.tick || uiAutomation.rootInActiveWindow?.windowId!=window) return null
            return window to after
        }
        var pre:Pair<Int,MenuClockObservation>?=null
        for(attempt in 0 until 40) {
            pre=witness()
            if(pre!=null) break
            SystemClock.sleep(65L)
        }
        val first=checkNotNull(pre) { "No single paused Vesperwake window for ${labels.joinToString()}" }
        val image=checkNotNull(uiAutomation.takeScreenshot()) { "No composited image for $name" }
        try {
            val last=checkNotNull(witness()) { "Modal no longer visible immediately after $name capture" }
            check(first.first==last.first && first.second.modalRevision==last.second.modalRevision &&
                first.second.tick==last.second.tick) { "Modal window or paused tick changed during $name capture" }
            val path=File(targetContext.filesDir,name).toPath()
            java.nio.file.Files.newOutputStream(path,java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.WRITE).use { out ->
                check(image.compress(Bitmap.CompressFormat.PNG,100,out))
            }
            checkpoint("qualified-modal-$name-window-${first.first}-revision-${first.second.modalRevision}-tick-${first.second.tick}")
        } finally { image.recycle() }
    }

    private fun dismissDialog(marker: String, restored: String) {
        target(marker)
        val now = SystemClock.uptimeMillis()
        fun back(action: Int) = KeyEvent(now, SystemClock.uptimeMillis(), action,
            KeyEvent.KEYCODE_BACK, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
        val down = uiAutomation.injectInputEvent(back(KeyEvent.ACTION_DOWN), true)
        val up = uiAutomation.injectInputEvent(back(KeyEvent.ACTION_UP), true)
        check(down && up) { "Could not inject Back while dialog was visible: $marker" }
        button(restored)
    }
    private data class SavedSlot(val bytes:ByteArray,val world:Sandbox)
    private fun decoded(fileName:String):SavedSlot? = runCatching {
        val file=File(targetContext.filesDir,fileName)
        require(file.length() in 1L..Sandbox.MAX_SAVE_LENGTH.toLong())
        val data=file.readBytes()
        SavedSlot(data,Sandbox.decode(data))
    }.getOrNull()
    private fun awaitSlot(fileName:String,why:String,passed:(Sandbox)->Boolean):SavedSlot {
        repeat(85) {
            val current=decoded(fileName)
            if(current!=null && passed(current.world)) return current
            SystemClock.sleep(120)
        }
        val last=decoded(fileName)
        error("No matching $why in $fileName; last decoded seed=${last?.world?.seed}, x=${last?.world?.x}, tick=${last?.world?.clockTicks}, size=${last?.bytes?.size}")
    }
    private fun scrollDialogTo(label:String,exact:Boolean=false):AccessibilityNodeInfo {
        repeat(10) {
            find(label,exact)?.let { return it }
            val root=uiAutomation.rootInActiveWindow
            val nodes=ArrayDeque<AccessibilityNodeInfo>()
            if(root?.packageName?.toString()==targetContext.packageName) nodes.add(root)
            var count=0
            while(nodes.isNotEmpty() && count++<384) {
                val node=nodes.removeFirst()
                val scrollable=node.className?.toString()==android.widget.ScrollView::class.java.name ||
                    node.className?.toString()==android.widget.ListView::class.java.name
                if(node.isVisibleToUser && scrollable &&
                    node.actionList.any { it.id==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }) {
                    check(node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                    break
                }
                for(i in 0 until node.childCount.coerceAtMost(48)) node.getChild(i)?.let { nodes.add(it) }
            }
            SystemClock.sleep(155)
        }
        error("No visible scrollable dialog item: $label")
    }
    private fun dialogAction(label:String,row:AccessibilityNodeInfo=target(label)) {
        var item:AccessibilityNodeInfo?=row
        repeat(4) {
            val n=item ?: error("No actionable dialog row: $label")
            if(n.isVisibleToUser && n.isEnabled && n.isClickable) {
                if(n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
                val bounds=Rect(); n.getBoundsInScreen(bounds)
                check(!bounds.isEmpty) { "Dialog row became invisible: $label" }
                val now=SystemClock.uptimeMillis()
                for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
                    val event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,bounds.exactCenterX(),bounds.exactCenterY(),0)
                    event.source=InputDevice.SOURCE_TOUCHSCREEN
                    try { check(uiAutomation.injectInputEvent(event,true)) { "Dialog row touch rejected: $label" } }
                    finally { event.recycle() }
                }
                return
            }
            item=n.parent
        }
        error("No actionable dialog row: $label")
    }
    private fun riverReport(stage:String,save:ByteArray):org.json.JSONObject {
        val active=resumed as MainActivity
        val latch=java.util.concurrent.CountDownLatch(1)
        var reply:String?=null
        runOnMainSync { active.captureRiverReport { reply=it; latch.countDown() } }
        check(latch.await(6,java.util.concurrent.TimeUnit.SECONDS))
        val frozen=checkNotNull(reply)
        val report=org.json.JSONObject(frozen)
        check(report.getString("snapshot_stage")=="pre_picker_immutable")
        check(report.getString("game_commit").length==40 && report.getString("engine_commit").length==40)
        check(report.getString("manifest_sha256_lf").length==64)
        val w=report.getJSONObject("world")
        check(w.getInt("terrain_profile")==4 && w.getInt("size")==0)
        if(stage=="after") check(w.getLong("last_commit_crc32")==java.util.zip.CRC32().apply { update(save) }.value)
        val dest=File(targetContext.filesDir,"switch-river-$stage.json")
        if(android.os.Build.VERSION.SDK_INT>=29) {
            RiverDocumentTest.verify(dest,frozen)
        } else dest.writeText(frozen)
        return report
    }

    private fun enterSignedSeed(seed:Long)=enterEditor("World seed, signed 64-bit integer",seed.toString())
    private fun enterEditor(description:String,value:String) {
        repeat(60) {
            val nodes=ArrayDeque<AccessibilityNodeInfo>()
            val root=uiAutomation.rootInActiveWindow
            if(root?.packageName?.toString()==targetContext.packageName) nodes.add(root)
            var visited=0
            while(nodes.isNotEmpty() && visited++<256) {
                val n=nodes.removeFirst()
                if(n.isVisibleToUser && n.isEditable && n.contentDescription?.toString()==description) {
                    val args=Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value) }
                    check(n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)) { "$description rejected the value" }
                    return
                }
                for(i in 0 until n.childCount.coerceAtMost(40)) n.getChild(i)?.let { nodes.add(it) }
            }
            SystemClock.sleep(150)
        }
        error("No visible editor: $description")
    }
    private fun switchObserved(previous:Activity,flag:String) {
        val preferences=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        repeat(90) {
            val shown=resumed
            if(shown!=null && shown!==previous && preferences.getString("active",null)==flag) {
                button("Jump")
                return
            }
            SystemClock.sleep(150)
        }
        error("No native Activity recreation into slot $flag")
    }
    private fun worlds(trace:String?=null) {
        fun mark(stage:String) { if(trace!=null) checkpoint("$trace-$stage") }
        waitForVulkanInputWitness()
        mark("survey-touch"); openSurvey(); target("A Light to Come Back To")
        mark("trailmarks-open"); dialogAction("Manage"); target("Session trailmarks")
        mark("expeditions-open")
        dialogAction("Worlds"); target("Expeditions")
        // Do not mistake the loading dialog, which has the same title, for the ready list.
        target("Original world")
        mark("expeditions-ready")
    }
    private fun parkAndFenceSlotWorld() {
        val paused=checkNotNull(resumed as? MainActivity)
        runOnMainSync { check(paused.moveTaskToBack(true)) { "Could not park slot Activity" } }
        val limit=SystemClock.uptimeMillis()+6_000L
        while(resumed===paused && SystemClock.uptimeMillis()<limit) SystemClock.sleep(25L)
        check(resumed!==paused) { "Slot Activity did not pause" }
        val fence=java.util.concurrent.CountDownLatch(1)
        runOnMainSync { paused.afterWorldLaneForDebug(Runnable { fence.countDown() }) }
        check(fence.await(6L,java.util.concurrent.TimeUnit.SECONDS)) { "Paused slot save lane did not settle" }
    }
    private fun verifyFieldRouteSeed() {
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.ONE
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        fun hasAnySlotFile():Boolean=checkNotNull(targetContext.filesDir.list()).any { file ->
            com.shamelessabyss.vesperwake.core.WorldSlot.entries.any { file.startsWith(it.basename) }
        }
        fun vacant():Boolean=checkNotNull(targetContext.filesDir.list()).none { it.startsWith(slot.basename) }
        check(!prefs.contains("active") && !hasAnySlotFile()) {
            "Field-route smoke requires fresh disposable app data; no owner worlds were touched"
        }
        val guideSeed=com.shamelessabyss.vesperwake.core.FirstLightRoute.SEED
        check(guideSeed==6L)
        fun awaitEditable(expected:String) {
            repeat(55) {
                val nodes=ArrayDeque<AccessibilityNodeInfo>()
                val root=uiAutomation.rootInActiveWindow
                if(root?.packageName?.toString()==targetContext.packageName) nodes.add(root)
                var count=0
                while(nodes.isNotEmpty() && count++<256) {
                    val node=nodes.removeFirst()
                    if(node.isVisibleToUser && node.isEditable &&
                        node.contentDescription?.toString()=="World seed, signed 64-bit integer" &&
                        node.text?.toString()==expected) return
                    for(i in 0 until node.childCount.coerceAtMost(40)) node.getChild(i)?.let { nodes.add(it) }
                }
                SystemClock.sleep(80L)
            }
            error("World seed wasn't editable with expected value $expected")
        }
        fun openEmpty(trace:String) {
            waitForStableDock()
            worlds(trace)
            val active=target("Original world")
            check(active.text.toString().contains(" · active") && !active.isEnabled &&
                active.actionList.none { it.id==AccessibilityNodeInfo.ACTION_CLICK }) {
                "Active ordinary world must remain readable but not actionable"
            }
            val ownerWindow=active.windowId
            val bounds=Rect(); active.getBoundsInScreen(bounds); check(!bounds.isEmpty)
            val now=SystemClock.uptimeMillis()
            for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
                checkpoint("$trace-disabled-row-touch-$action")
                val event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,bounds.exactCenterX(),bounds.exactCenterY(),0)
                event.source=InputDevice.SOURCE_TOUCHSCREEN
                try { check(uiAutomation.injectInputEvent(event,true)) }
                finally { event.recycle() }
            }
            // Continuous frames can keep the main queue from going idle. Wait
            // for the exact modal to remain visible after actual native touch.
            repeat(3) {
                SystemClock.sleep(95L)
                check(target("Expeditions").windowId==ownerWindow &&
                    target("Original world").let { it.windowId==ownerWindow && !it.isEnabled &&
                        it.text.toString().contains(" · active") } &&
                    !prefs.contains("active") && vacant()) {
                    "Touch on disabled Original world changed the active slot or modal"
                }
            }
            checkpoint("$trace-disabled-row-remained-in-same-expeditions-window")
            dialogAction("World 1 · empty"); openFixturePlanner(1)
            checkpoint("$trace-seed-editor-opened")
        }
        launch(); button("Jump")
        val original=checkNotNull(resumed as? MainActivity)
        openEmpty("field-route-cancel")
        scrollDialogTo("Choose field route · Vitrial Road")
        dialogAction("Choose field route · Vitrial Road")
        awaitEditable("-8")
        checkpoint("field-route-vitrial-prefill-visible")
        check(vacant() && !prefs.contains("active") && resumed===original)
        enterSignedSeed(-42L)
        awaitEditable("-42")
        checkpoint("field-route-edited-signed-value-visible")
        check(vacant() && !prefs.contains("active") && resumed===original)
        dialogAction("Cancel"); button("Survey")
        val drained=java.util.concurrent.CountDownLatch(1)
        original.afterWorldLaneForDebug { drained.countDown() }
        check(drained.await(5,java.util.concurrent.TimeUnit.SECONDS))
        check(vacant() && !prefs.contains("active") && resumed===original) {
            "The field route prefill or Cancel created a slot or switched the active world"
        }
        checkpoint("field-route-cancel-left-slot-vacant")
        openEmpty("field-route-create")
        dialogAction("Choose field route · First Light Below")
        awaitEditable(guideSeed.toString())
        checkpoint("field-route-first-light-prefill-visible")
        check(vacant())
        dialogAction("Create")
        switchObserved(original,slot.name)
        val created=awaitSlot(slot.basename,"explicitly created field route") { it.seed==guideSeed }
        check(created.world.x==Sandbox.begin(guideSeed).x)
        checkpoint("native-vitrial-prefill-cancelled-with-no-world-then-first-light-created-exact-six")
    }

    private fun verifyStaleFieldRouteSeed() {
        check(BuildConfig.DEBUG) { "A stale route needs a disposable debug test run" }
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.ONE
        val slots=com.shamelessabyss.vesperwake.core.WorldSlot.entries
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        val folder=targetContext.filesDir
        val fixture=File(folder,slot.basename)
        fun folderNames()=checkNotNull(folder.list()).toList()
        check(!prefs.contains("active") && folderNames().none { name ->
            slots.any { name.startsWith(it.basename) }
        }) { "This smoke requires unused test-local app data; no files were opened" }

        launch(); button("Jump"); waitForStableDock()
        val original=checkNotNull(resumed as? MainActivity)
        worlds()
        dialogAction("World 1 · empty"); openFixturePlanner(1)
        dialogAction("Choose field route · First Light Below")
        val seed=com.shamelessabyss.vesperwake.core.FirstLightRoute.SEED
        val seedEditor=target(seed.toString())
        check(seed==6L && seedEditor.isEditable && seedEditor.text.toString()==seed.toString())
        check(!prefs.contains("active") && resumed===original)
        val bytes=Sandbox.begin(seed).encode()
        val inserted=java.util.concurrent.CompletableFuture<Unit>()
        original.afterWorldLaneForDebug {
            try {
                check(folderNames().none { it.startsWith(slot.basename) })
                java.nio.channels.FileChannel.open(fixture.toPath(),
                    java.nio.file.StandardOpenOption.CREATE_NEW,java.nio.file.StandardOpenOption.WRITE).use { channel ->
                    val data=java.nio.ByteBuffer.wrap(bytes)
                    while(data.hasRemaining()) check(channel.write(data)>0)
                    channel.force(true)
                }
                inserted.complete(Unit)
            } catch(t:Throwable) { inserted.completeExceptionally(t) }
        }
        inserted.get(5,java.util.concurrent.TimeUnit.SECONDS)
        check(decoded(slot.basename)?.world?.seed==seed)
        check(fixture.readBytes().contentEquals(bytes))
        dialogAction("Create")
        target("This slot contains a world. It was not opened.")
        check(resumed===original && !prefs.contains("active"))
        dialogAction("Back to worlds")
        val listed=target("World 1 · seed $seed").text.toString()
        check(!listed.contains(" · active"))
        check(target("Original world").text.toString().endsWith(" · active"))
        check(resumed===original && !prefs.contains("active"))
        check(fixture.readBytes().contentEquals(bytes)) { "The denied action modified the fixture" }
        check(folderNames().filter { it.startsWith(slot.basename) }==listOf(slot.basename)) {
            "The denied action added a slot-side file"
        }
        dismissDialog("Expeditions","Jump")
        checkpoint("stale-field-route-did-not-open-or-modify-existing-same-seed-world")
    }

    /** Disposable QA only. Create siblings through the same picker, never write a slot file. */
    private fun checkCut(b:java.nio.ByteBuffer,cut:Pair<Int,Int>) {
        // VPC1 header 38, then VSPR header and four inventory counts.
        check(b.getInt(38)==0x56535052 && b.getInt(79)>=1)
        val count=b.getInt(95)
        check(count in 1..(b.limit()-99)/9)
        check((0 until count).count {
            val pos=99+it*9
            b.getInt(pos)==cut.first && b.getInt(pos+4)==cut.second && b.get(pos+8).toInt()==0
        }==1)
        checkpoint("persisted-cut-${cut.first}-${cut.second}-moss-${b.getInt(79)}")
    }
    /** No grants, fixture terrain, direct actions or writes to a slot. */
    private fun overdriveMoveTile(seed:Long) {
        val field=descriptiveView("Vesperwake world")
        val pose=java.util.concurrent.atomic.AtomicReference<DrawnPrisma>()
        val aim=java.util.concurrent.atomic.AtomicReference<DrawnBuildPreview>()
        runOnMainSync {
            field.setTag(R.id.vesper_prisma_proof,pose)
            field.setTag(R.id.vesper_build_target_proof,aim)
        }
        fun awaitState(match:(DrawnPrisma)->Boolean):DrawnPrisma {
            repeat(500){pose.get()?.let{ if(match(it))return it };SystemClock.sleep(15)}
            error("No Overdrive frame for tile transfer ${pose.get()} ${aim.get()}")
        }
        fun awaitTarget(match:(DrawnBuildPreview)->Boolean):DrawnBuildPreview {
            repeat(400){aim.get()?.let{ if(match(it))return it };SystemClock.sleep(20)}
            error("Overdrive reticle did not settle ${aim.get()}")
        }
        try {
            val start=awaitState{it.nativeSeed==seed && it.mineMode && it.grounded && it.moss==0}
            val sx=kotlin.math.floor(start.x).toInt()
            val sy=kotlin.math.round(start.y+.72).toInt()
            val rect=fieldRect()
            val tray=inputFloor()
            val loc=IntArray(2)
            runOnMainSync {tray.getLocationOnScreen(loc)}
            val x=rect.left+rect.width()*.65f
            val y=rect.top+(loc[1]-rect.top)*.67f
            val radius=minOf(53*field.resources.displayMetrics.density,rect.width()*.14f,(loc[1]-rect.top)*.17f)
            checkpoint("overdrive-source-$sx-$sy")
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { fingers ->
                fingers.down(5,x,y)
                fingers.move(5 to (x to (y+radius)))
                awaitState {it.moss==1 && it.terrainEpoch>start.terrainEpoch}
                fingers.up(5)
            }
            val mined=awaitState {it.moss==1 && it.grounded && it.y>start.y+.6}
            capture("switch-overdrive-mined.png")
            val where=IntArray(2)
            val moss=descriptiveView("Moss, 1 available")
            runOnMainSync {
                moss.getLocationOnScreen(where)
                where[0]+=moss.width/2;where[1]+=moss.height/2
            }
            pointTap(PointF(where[0].toFloat(),where[1].toFloat()))
            awaitState{!it.mineMode && it.tick>mined.tick}
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { fingers ->
                fingers.down(5,x,y)
                fingers.move(5 to (x to (y-rect.height()*.15f)))
                val t=awaitTarget{it.stock==1 && it.status==com.shamelessabyss.vesperwake.core.PlacementStatus.READY}
                val tx=checkNotNull(t.x); val ty=checkNotNull(t.y)
                check(sx!=tx || sy!=ty)
                capture("switch-overdrive-reticle.png")
                clickNativeAction("Use",byDescription=true)
                awaitTarget{it.committed==true && it.stock==0 && it.tick>t.tick}
                fingers.up(5)
                val committed=awaitState{it.moss==0 && it.terrainEpoch>mined.terrainEpoch}
                awaitState{it.tick>=committed.tick+18 && it.moss==0}
                waitForVulkanInputWitness()
                capture("switch-overdrive-placed.png")
                File(targetContext.filesDir,"switch-overdrive-cells.txt").writeText("$sx $sy $tx $ty")
                checkpoint("overdrive-placed-$sx-$sy-at-$tx-$ty")
            }
        } finally {
            runOnMainSync {
                field.setTag(R.id.vesper_prisma_proof,null)
                field.setTag(R.id.vesper_build_target_proof,null)
            }
        }
    }
    private fun checkPool(b:java.nio.ByteBuffer) {
        val end=b.limit()-4
        val i=(end-28 downTo 52).first { b.getInt(it)==0x45464c31 && b.getInt(it-4)==end-it }
        val page=b.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN)
        check(page.getInt(i+4)==17 && page.getInt(i+8)==18)
        val mass=b.getShort(i-6).toInt()*1000
        val cells=page.getInt(i+20)
        check(cells in 1..306 && page.getLong(i+12)>0)
        var lower=0
        var sum=0
        for(n in 0 until cells) {
            val pos=i+24+n*11
            val qty=page.getShort(pos+9).toInt()
            check(qty in 1..1000 && page.get(pos+8).toInt()==1)
            sum+=qty
            if(page.getInt(pos+4)>5) lower+=qty
        }
        check(sum==mass && lower>0)
        val note="pool-mass-$mass-below-$lower"
        checkpoint(note)
    }

    private fun checkOverdriveSave(b:java.nio.ByteBuffer) {
        val (sx,sy,tx,ty)=File(targetContext.filesDir,"switch-overdrive-cells.txt").readText().split(" ").map{it.toInt()}
        check(b.get(33).toInt()=='C'.code && b.getInt(38)==0x56535052 && b.getInt(79)==0)
        val n=b.getInt(95)
        check(n in 2..(b.limit()-99)/9)
        fun edited(x:Int,y:Int,t:Int)=(0 until n).count {
            val i=99+9*it
            b.getInt(i)==x && b.getInt(i+4)==y && b.get(i+8).toInt()==t
        }==1
        check(edited(sx,sy,0) && edited(tx,ty,1))
        checkpoint("overdrive-persisted-$sx-$sy-at-$tx-$ty-moss-0")
    }

    // New VPC1 saves can still contain the airborne starting Y. Compare
    // settled players and actual rendered cells at equal world coordinates.
    private data class Opening(val x:Int,val y:Int,val beds:List<Byte>)
    private fun settledOpening(seed:Long):Opening {
        val field=descriptiveView("Vesperwake world")
        val pose=java.util.concurrent.atomic.AtomicReference<DrawnPrisma>()
        runOnMainSync { field.setTag(R.id.vesper_prisma_proof,pose) }
        try {
            repeat(500) {
                val p=pose.get()
                val cells=p?.geology
                if(p!=null && cells!=null && p.nativeSeed==seed && p.grounded && p.tick>=12) {
                    val x=kotlin.math.floor(p.x).toInt()
                    val y=kotlin.math.round(p.y+.72).toInt()
                    val beds=ArrayList<Byte>(17*13)
                    for(row in y-6..y+6) for(col in x-8..x+8) {
                        check(col-p.fieldLeft in 0 until p.fieldWidth)
                        beds.add(cells[(row-p.fieldTop)*p.fieldWidth+col-p.fieldLeft])
                    }
                    check(beds.distinct().size>=2)
                    return Opening(x,y,beds)
                }
                SystemClock.sleep(20)
            }
            error("No grounded Overdrive frame on the opening bank")
        } finally { runOnMainSync { field.setTag(R.id.vesper_prisma_proof,null) } }
    }

    /** Cold launch through the exact River title UI on a fresh installation. */
    private fun verifyActionStrip() {
        val profile=IntArray(28).apply { this[27]=0x54524c31 }
        val stats=IntArray(28).apply { this[7]=80 }
        val pulse=IntArray(28).apply { this[0]=0x574c4431 }
        val page=RootsPanel(0,stats,IntArray(0),IntArray(0))
        for(mask in 0..7) {
            val codes=intArrayOf(8,9,26)
            val p=pulse.copyOf()
            for(i in 0..2)if(mask and (1 shl i)!=0)p[codes[i]]=80+i
            val view=WaterRoad(profile,1L,p,page)
            check(view.quietTrail && view.permits(17))
            val buttons=(0 until view.shortcutCount).map { view.shortcut(it) }
            check(buttons==listOf(17)+(3..5).filter { view.slot(it)!=0 })
            check(buttons.all { view.permits(it) })
        }
        check(!WaterRoad(profile,1L,pulse.copyOf().apply { this[14]=1 },page).quietTrail)
        check(!WaterRoad(profile.copyOf().apply { this[2]=1 },1L,pulse,page).quietTrail)
        check(!WaterRoad(profile,1L,pulse.copyOf().apply { this[19]=0x42570005 },page).quietTrail)
    }
    private data class Page(val window:Int,val button:Boolean,val title:Rect,val marker:Rect)

    // Accessibility can publish the next tab before SurfaceFlinger displays
    // it. Only save the actual checked bitmap, after two matching headers.
    private inner class PackShots {
        private var lastTitle:IntArray?=null
        fun select(tab:String) {
            // A narrow header puts hidden destinations under More. Only
            // accept the tab itself, never a recipe containing its name.
            if(find(tab,true)==null) {
                dialogAction("More")
                target("Destinations")
            }
            dialogAction(tab,scrollDialogTo(tab,true))
        }
        fun pageShot(tab:String,label:String,file:String) {
            fun active():AccessibilityNodeInfo? {
                val item=find(tab,true) ?: return null
                if(item.isClickable)return item.takeIf { it.isSelected && it.isEnabled }
                // NightPack's menu-only layout replaces the selected key
                // with the active tab's teal heading inside the scroll view.
                return item.takeIf { find("More",true)?.windowId==it.windowId &&
                    (android.os.Build.VERSION.SDK_INT<28 || it.isHeading) }
            }
            fun witness():Page? {
                val title=active() ?: return null
                val marker=find(label,true) ?: return null
                if(marker.isClickable!=(tab!="Gear"))return null
                if(title.windowId!=marker.windowId || title.windowId!=uiAutomation.rootInActiveWindow?.windowId)return null
                val a=Rect().also { title.getBoundsInScreen(it) }
                val b=Rect().also { marker.getBoundsInScreen(it) }
                if(a.isEmpty || b.isEmpty || a.bottom>b.top)return null
                return Page(title.windowId,title.isClickable,a,b)
            }
            val end=SystemClock.uptimeMillis()+8000
            while(active()==null && SystemClock.uptimeMillis()<end)SystemClock.sleep(65)
            check(active()!=null) { "No active Pack tab $tab" }
            val marker=scrollDialogTo(label,true)
            marker.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            uiAutomation.waitForIdle(300,3000)
            // The tree and the compositor can be several frames apart.
            // Measure within the actual on-screen bounds, not nominal dp
            // offsets. Ignore the lit/focused rim and the moving world.
            fun pixels(image:Bitmap,r:Rect):IntArray? {
                if(r.left<0 || r.top<0 || r.right>image.width || r.bottom>image.height)return null
                val box=Rect(r).apply { inset(width()/12,height()/6) }
                return IntArray(box.width()*box.height()).also {
                    image.getPixels(it,0,box.width(),box.left,box.top,box.width(),box.height())
                }
            }
            fun presented(image:Bitmap,page:Page):IntArray? {
                val title=pixels(image,page.title) ?: return null
                val row=pixels(image,page.marker) ?: return null
                if(title.contentEquals(lastTitle))return null
                fun teal(c:Int)=android.graphics.Color.red(c) in 90..170 &&
                    android.graphics.Color.green(c)>180 && android.graphics.Color.blue(c)>170
                if(page.button) {
                    // VesperSurface.ACTION has a blue-green face and
                    // amber label. KEY is purple even when focused.
                    if(title.count { android.graphics.Color.green(it)-android.graphics.Color.red(it)>22 &&
                        android.graphics.Color.blue(it) in 60..110 } < title.size/2)return null
                    if(title.count { android.graphics.Color.red(it)>195 &&
                        android.graphics.Color.green(it)-android.graphics.Color.blue(it)>24 }<4)return null
                } else if(title.count(::teal)<4)return null
                if(row.count { if(tab=="Gear")teal(it) else android.graphics.Color.red(it)>190 &&
                        android.graphics.Color.blue(it)>190 }<4)return null
                return title
            }
            var attempts=0
            var prior:Page?=null
            var priorInk:IntArray?=null
            while(SystemClock.uptimeMillis()<end && attempts<20) {
                attempts++
                val before=witness()
                if(before!=null) {
                    val raw=uiAutomation.takeScreenshot()
                    val image=if(raw!=null && android.os.Build.VERSION.SDK_INT>=26 && raw.config==Bitmap.Config.HARDWARE)
                        try { raw.copy(Bitmap.Config.ARGB_8888,false) } finally { raw.recycle() }
                    else raw
                    if(image!=null)try {
                        val title=presented(image,before)
                        // Keep only a stable header, even while the sheet
                        // resizes or the body scrolls to expose the row.
                        if(title!=null && prior==before && title.contentEquals(priorInk) && witness()==before) {
                            // Write this very bitmap. A second capture would
                            // disconnect the pixel proof from the artifact.
                            savePng(file,image)
                            lastTitle=title
                            checkpoint("pack-presented-$tab-attempt-$attempts")
                            return
                        }
                        prior=before
                        priorInk=title
                    } finally { image.recycle() }
                }
                SystemClock.sleep(90)
            }
            error("No fresh compositor frame for $tab / $label ($file) after $attempts attempts")
        }
    }

    private fun packShots() = PackShots().run {
        pageShot("Pack","Favorites","create-pack.png")
        select("Gear")
        pageShot("Gear","Tools and building materials","create-gear.png")
        select("Craft")
        pageShot("Craft","Pinned","create-recipes.png")
    }
    private fun nightThumbs() {
        verifyActionStrip()
        launch()
        runOnMainSync { verifyJumpContact(checkNotNull(resumed)) }
        waitForVulkanInputWitness()
        waitForStableDock()
        // Inspect the real production JNI/Vulkan path before showing any
        // synthetic editor. A shader-only image cannot satisfy this check.
        var report=""
        runOnMainSync {
            report=(checkNotNull(resumed) as MainActivity).buildEidolithDiagnosticsJson()
        }
        val backend=org.json.JSONObject(report).getJSONObject("renderer_backend").getJSONObject("lumen")
        check(backend.getBoolean("proven_direct_vulkan"))
        val scenery=backend.getJSONObject("scenery")
        fun stat(key:String)=scenery.getInt(key)
        val active=stat("limit_per_sky")
        val allocated=stat("allocated_per_sky")
        check(allocated in setOf(800,8192) && active in setOf(800,1600,2048,4096,8192) && active<=allocated)
        check(stat("draw_calls")==1 && stat("skies") in 1..2 && stat("terrain")>0)
        check(stat("emitted") in 1..stat("skies")*active && stat("dropped")==0)
        check(stat("attempted")==stat("emitted")+stat("culled")+stat("deferred")+stat("dropped"))
        check(stat("instances")<=stat("slot_instances") && stat("slot_instances")==54869+2*allocated)
        check(stat("instances")==stat("terrain")+stat("emitted")+stat("trees")+stat("creatures")+
            stat("other_scenery")+stat("foreground"))
        check(backend.getLong("dropped_critical_quads")==0L)
        android.util.Log.i("LumenVista","VISTA_PRESENT_PASS $scenery")
        VistaEditorChecks.verify(this,checkNotNull(resumed))
        waitForStableDock()
        runOnMainSync { ForgeControlChecks.verify(checkNotNull(resumed)) }
        ForgeJourney.cancellation(checkNotNull(resumed),this,::capture)
        waitForStableDock()
        val field=descriptiveView("Vesperwake world")
        val box=Rect()
        runOnMainSync { check(field.getGlobalVisibleRect(box)) }
        val mx=box.left+box.width()*.16f
        val ax=box.left+box.width()*.65f
        val y=box.top+(button("Ward").y-24*field.resources.displayMetrics.density-box.top)*.67f
        val d=minOf(box.width(),box.height())*.115f
        val lost=AtomicBoolean()
        var runs=0
        for(first in listOf(2,9,14)) for(second in listOf(14,9,2)) if(second!=first) {
            val third=25-first-second
            val extra=button(if(runs%2==0)"Jump" else "Guard")
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { fingers ->
                fingers.down(2,mx,y)
                fingers.down(9,ax,y)
                fingers.move(2 to (mx+d to y),9 to (ax-d*.69f to y-d*.42f))
                witnessThumb(true,true,lost)
                fingers.down(14,extra.x,extra.y)
                witnessThumb(true,true,lost)
                if(runs==0) {
                    // An input acknowledgement can precede the SurfaceView present.
                    SystemClock.sleep(400)
                    witnessThumb(true,true,lost)
                    capture("create-thumbs.png")
                }
                val remaining=mutableSetOf(2,9,14)
                for(id in listOf(first,second,third)) {
                    fingers.up(id)
                    remaining.remove(id)
                    witnessThumb(2 in remaining,9 in remaining,lost)
                }
            }
            checkpoint("three-finger-release-$first-$second-$third")
            runs++
        }
        check(runs==6)
        touch("Survey")
        target("Minimap")
        val stop=SystemClock.uptimeMillis()+6000
        val picture=Rect()
        while(SystemClock.uptimeMillis()<stop) {
            val nodes=uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Explored map")
            val map=nodes?.firstOrNull { it.contentDescription?.startsWith("Explored map.")==true && it.isVisibleToUser }
            if(map!=null) {
                map.getBoundsInScreen(picture)
                if(picture.height()>=120*field.resources.displayMetrics.density)break
            }
            SystemClock.sleep(60)
        }
        check(picture.height()>=120*field.resources.displayMetrics.density) { "Collapsed map $picture" }
        SystemClock.sleep(300)
        capture("create-visit-map.png")
        fun mapButton(label:String) {
            val until=SystemClock.uptimeMillis()+6000
            while(SystemClock.uptimeMillis()<until) {
                val item=find(label,true)
                if(item!=null && item.isEnabled && item.isClickable &&
                    item.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
                SystemClock.sleep(70)
            }
            error("No active map button $label")
        }
        fun mapText(accept:(String)->Boolean):String {
            val until=SystemClock.uptimeMillis()+8000
            var since=0L
            var message=""
            while(SystemClock.uptimeMillis()<until) {
                val nodes=uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Explored map")
                val image=nodes?.firstOrNull { it.isVisibleToUser &&
                    it.contentDescription?.startsWith("Explored map.")==true }
                val bounds=Rect()
                image?.getBoundsInScreen(bounds)
                val next=image?.contentDescription?.toString().orEmpty()
                if(next!=message || bounds!=picture || bounds.isEmpty || !accept(next)) {
                    message=next
                    picture.set(bounds)
                    since=SystemClock.uptimeMillis()
                } else if(SystemClock.uptimeMillis()-since>=250) return message
                SystemClock.sleep(65)
            }
            error("Map did not settle at $picture. Last readout $message")
        }
        mapButton("You")
        mapText { "Center " in it }
        mapButton("Pins")
        val aiming=mapText { "set A" in it && "Center " in it }
        val center=checkNotNull(Regex("""Center (-?\d+), (-?\d+)""").find(aiming)).groupValues
        val span=checkNotNull(Regex("""(\d+) tiles across""").find(aiming)).groupValues[1].toInt()
        val coords="at ${center[1].toInt()+1}, ${center[2]}"
        // One tile east of the centered player is in the immediate sight ring.
        // Use the measured image and its current scale, independent of density.
        TouchSession { uiAutomation.injectInputEvent(it,true) }.use { finger ->
            finger.down(2,picture.exactCenterX()+picture.width().toFloat()/span,picture.exactCenterY())
            finger.up(2)
        }
        mapText { "Pin A E 1 tile" in it && coords in it }
        capture("create-map-pin.png")
        dialogAction("Close")
        waitForVulkanInputWitness()
        touch("Survey")
        mapText { "Pin A" in it && coords in it && "Session" in it }
        capture("create-map-pin-reopened.png")
        fun guideChoice(label:String,photo:Boolean=false) {
            mapButton("Guide")
            val option=target(label)
            val row=Rect()
            option.getBoundsInScreen(row)
            check(!row.isEmpty)
            uiAutomation.waitForIdle(150,2000)
            if(photo) capture("create-map-guide.png")
            target(label).getBoundsInScreen(row)
            check(!row.isEmpty)
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { finger ->
                finger.down(2,row.exactCenterX(),row.exactCenterY())
                finger.up(2)
            }
        }
        guideChoice("Stop following",true)
        mapText { "Session" in it && "Pin A" !in it }
        guideChoice("Follow Pin A")
        mapText { "Pin A E 1 tile" in it && coords in it && "Session" in it }
        checkpoint("session-guide-stop-follow-without-map-edit")
        mapButton("Pins")
        mapButton("★A")
        mapText { "move A" in it && coords in it }
        mapButton("Clear")
        mapText { "set A" in it && "Pin A" !in it }
        mapButton("Done")
        mapText { "Select to center on player" in it && "Pin A" !in it }
        checkpoint("session-map-pin-tap-reopen-clear")
        dialogAction("Close")
        waitForVulkanInputWitness()
        touch("Pack")
        packShots()
        dialogAction("Close")
        waitForVulkanInputWitness()
        witnessThumb(false,false,lost)
        touch("Pause")
        dialogAction("Controls")
        target("Mobile controls")
        capture("create-settings.png")
        dialogAction("Cancel")
        waitForVulkanInputWitness()
    }

    /** Only after the Classic hand, map, pack and settings checks. The
     * unopened branch is earned by ConvergenceJourney. From here every
     * command, including opening that expedition, is a screen touch. */
    private fun freeholdTouch(earned:ByteArray):String {
        check(BuildConfig.DEBUG && BuildConfig.NIGHTFALL && BuildConfig.RIVER_REPORT &&
            targetContext.packageName=="com.shamelessabyss.vesperwake.qa.river")
        val slot=WorldSlot.ONE
        val classic=checkNotNull(resumed)
        touch("Pause")
        target("Resume expedition")
        WorldLane.worker.submit {
            val dir=SlotDirectory(targetContext.filesDir.toPath())
            val current=expeditionPreferences(targetContext).getString("active",null)
            check((current==null || current==WorldSlot.LEGACY.name) && dir.files(slot).vacant)
            check(dir.createContinentalWithReceipt(slot,earned,5).status==WorldCreationStatus.CREATED)
            check(earned.contentEquals(dir.files(slot).primary.bytes))
        }.get(10,java.util.concurrent.TimeUnit.SECONDS)
        fun tapRow(label:String,world:Boolean=false,exact:Boolean=false) {
            val node=if(exact)scrollDialogTo(label,true) else target(label)
            val text=node.text.toString()
            check(node.isVisibleToUser && node.isEnabled)
            if(world)check(text.startsWith(slot.displayName+" ·") && "Nightfall" in text && "seed 541" in text)
            else check(text==label && node.isClickable) { "No live $label button: $text" }
            val rect=Rect()
            node.getBoundsInScreen(rect)
            check(!rect.isEmpty)
            pointTap(PointF(rect.exactCenterX(),rect.exactCenterY()))
        }
        tapRow("Worlds")
        target("seed 541")
        SystemClock.sleep(250) // Resolve the row again after the picker sizes its footer.
        tapRow("seed 541",world=true)
        switchObserved(classic,slot.name)
        waitForVulkanInputWitness()
        waitForStableDock()
        val field=descriptiveView("Vesperwake world")
        val pose=java.util.concurrent.atomic.AtomicReference<DrawnPrisma>()
        fun awaitSite(duel:Boolean):DrawnPrisma {
            var observedTick=-1L
            var observedRevision=0
            repeat(400) {
                val f=pose.get()
                val w=f?.wildlife
                if(f!=null && w!=null && w[0]==0x574c4431 && w[11]==7 && w[24]==3 &&
                    (if(duel) w[14] in 1..3 && w[26]==90
                    else w[14]==0 && w[26]==85 && w[9]==99 && w[22] and 1==0 && w[12]==0)) {
                    check(f.nativeSeed==541L && f.profile==0 && f.x in 85.0..<86.0)
                    check(f.moss==3 && f.earth==1 && f.stone==6 && f.lumen==0)
                    if(!duel)return f
                    // The first duel frame may still be behind the dismissing
                    // drawer. Withdraw carries the rendered phase revision.
                    // Require a second present with the same offer and time
                    // for one physical tap before the next phase invalidates it.
                    if(f.tick>observedTick && observedTick>=0 && w[10]==observedRevision &&
                        w[15]>=16 && find("Withdraw",true)?.isClickable==true &&
                        pose.get()?.wildlife?.get(10)==w[10])return f
                    observedTick=f.tick
                    observedRevision=w[10]
                }
                SystemClock.sleep(15)
            }
            error("Missing rendered Freehold duel=$duel, WLD1=${pose.get()?.wildlife?.contentToString()}")
        }
        runOnMainSync { field.setTag(R.id.vesper_prisma_proof,pose) }
        try {
            val start=awaitSite(false)
            touch("Interact · Hunt site")
            target("Quick actions")
            check(target("Awaken Chime").isClickable)
            target("Call Hollow Choir")
            uiAutomation.waitForIdle(150,2000)
            capture("create-freehold-actions.png")
            tapRow("Call Hollow Choir")
            val called=awaitSite(true)
            check(called.tick>start.tick)
            tapRow("Withdraw")
            val offer=checkNotNull(called.wildlife)
            checkpoint("freehold-withdraw-tick-${called.tick}-revision-${offer[10]}-remaining-${offer[15]}")
            val back=awaitSite(false)
            check(back.tick>called.tick)
            val visit="FREEHOLD_TOUCH_PASS seed=${back.nativeSeed} x=${back.x.toInt()} boss=7 stone=${back.stone} drawer=1 call=1 withdraw=1 chime=0"
            // Leave the real site, cross the ledge, then read the clue
            // in the ordinary Pack. Never install a second checkpoint.
            waitForVulkanInputWitness()
            waitForStableDock()
            val box=fieldRect()
            val mx=box.left+box.width()*.16f
            val my=box.top+(button("Ward").y-24*field.resources.displayMetrics.density-box.top)*.67f
            val span=minOf(box.width(),box.height())*.115f
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { fingers ->
                fingers.down(2,mx,my)
                fingers.move(2 to (mx-span to my))
                val until=SystemClock.uptimeMillis()+12000
                while((pose.get()?.x ?: 86.0)>81.5 && SystemClock.uptimeMillis()<until)SystemClock.sleep(12)
                fingers.up(2)
            }
            val stopped=checkNotNull(pose.get())
            check(stopped.x<=81.5)
            val until=SystemClock.uptimeMillis()+8000
            var dx=0
            while(SystemClock.uptimeMillis()<until) {
                val frame=pose.get()
                val p=frame?.wildlife
                if(frame!=null && p!=null && frame.grounded && frame.tick>stopped.tick+16 &&
                    SeamGarden.bearingTarget(p)==7) {
                    check(p[11]==0 && p[12]==0 && p[22]==0 && frame.stone==6)
                    dx=p[13]
                    check(dx==85-kotlin.math.floor(frame.x).toInt())
                    break
                }
                SystemClock.sleep(20)
            }
            check(dx>=4) { "No live trail after withdrawal at ${pose.get()?.x}" }
            touch("Pack")
            scrollDialogTo("Favorites",true)
            if(find("Hunts",true)==null) {
                tapRow("More",exact=true)
                target("Destinations")
            }
            tapRow("Hunts",exact=true)
            scrollDialogTo("Hunter’s field guide",true)
            val distance="$dx tiles east"
            val clue=scrollDialogTo("Your stones ring hollow")
            check(distance in clue.text.toString())
            val link="Tracks · Hollow Choir"
            scrollDialogTo(link,true)
            uiAutomation.waitForIdle(150,2000)
            PackShots().pageShot("Hunts",link,"create-traces.png")
            tapRow(link,exact=true)
            scrollDialogTo("Nullbloom seam",true)
            check(distance in scrollDialogTo("Follow violet spires").text.toString())
            dialogAction("Close")
            // Close may restore window focus a frame before input and the
            // native simulation resume. Wait for both, including settled insets.
            val closingTick=checkNotNull(pose.get()).tick
            waitForVulkanInputWitness()
            waitForStableDock()
            check(checkNotNull(pose.get()).tick>closingTick) { "No live frame after Hunts" }
            // A narrow or reordered belt can put the book outside the
            // viewport. Reveal the real button, then inject a screen touch.
            val journal=descriptiveView("Journal")
            runOnMainSync {
                check(journal is Button && journal.contentDescription.toString()=="Journal")
                journal.requestRectangleOnScreen(Rect(0,0,journal.width,journal.height),true)
            }
            waitForIdleSync()
            runOnMainSync {
                val visible=Rect()
                check(journal.isShown && journal.isEnabled && journal.hasWindowFocus() &&
                    journal.getLocalVisibleRect(visible) && visible.contains(journal.width/2,journal.height/2)) {
                    "Belt book has no visible centre: $visible"
                }
            }
            touch("Journal")
            try {
                // These controls occupy the first page in the 988 × 1024
                // Classic journey. Never scroll past them while the dialog
                // is still replacing its Pack layout or reading stores.
                fun awaitPage(section:String) {
                    val untilPage=SystemClock.uptimeMillis()+9000
                    while(SystemClock.uptimeMillis()<untilPage) {
                        val active=find("Journal",true) ?: find("More",true)
                        val page=find(section,true)
                        if(active?.isSelected==true && page?.isSelected==true &&
                            find("Expedition Journal",true)!=null &&
                            find("Discoveries",true)?.isClickable==true &&
                            find("Field notes",true)?.isClickable==true) return
                        SystemClock.sleep(60)
                    }
                    val labels=listOf("Journal","More","Pack","Expedition Journal","Around you",
                        "Discoveries","Field notes","Field journal").filter { find(it,true)!=null }
                    error("Belt did not show $section. Visible controls $labels")
                }
                awaitPage("Around you")
                uiAutomation.waitForIdle(150,3000)
                tapRow("Discoveries",exact=true)
                awaitPage("Discoveries")
                val selected=find("Journal",true) ?: target("More")
                check(selected.isSelected && find("Pack",true)?.isSelected!=true)
                tapRow("Field notes",exact=true)
                target("Field journal")
                dismissDialog("Field journal","Jump")
            } catch(problem:Exception) {
                runCatching { capture("create-belt-failure.png") }
                throw problem
            }
            waitForVulkanInputWitness()
            return visit+"\nTRACES_TOUCH_PASS seed=541 chime=0 boss=7 stone=6 dx=$dx"
        } finally {
            runOnMainSync { field.setTag(R.id.vesper_prisma_proof,null) }
        }
    }

    private fun openFixturePlanner(number:Int) {
        target("Start World $number")
        // The upgrade journey deliberately drives the actual Preview 08
        // package before installing this APK. That planner predates Nightfall.
        @Suppress("DEPRECATION")
        val installed=targetContext.packageManager.getPackageInfo(targetContext.packageName,0).versionCode
        if(BuildConfig.RIVER_REPORT && installed!=30013) {
            dialogAction("QA route fixtures")
            target("Moonfir Grove")
        }
    }

    // The current test APK also drives Preview 08 before adb install -r. Its
    // enum has no WorldSlot.Companion. Check the storage contract directly
    // instead of linking the cross-version route against either app's API.
    private class DriverSlot(val name:String,n:Int) {
        val basename=if(n==0)"vesperwake-world-v1.bin" else "vesperwake-world-slot-$n.bin"
        val displayName=if(n==0)"Original world" else "World $n"
    }
    private fun riverSlots()=listOf("LEGACY","ONE","TWO","THREE","FOUR","FIVE","SIX")
        .mapIndexed { n,name -> DriverSlot(name,n) }

    // Accessibility can expose Skip while SurfaceFlinger is still revealing
    // the launch window. Start the observation interval on a committed frame
    // of the focused app. Take one screenshot and keep the original color test.
    private fun awaitOpeningWindow(deadline:Long) {
        val frame=java.util.concurrent.CountDownLatch(1)
        var armed=false
        while(!armed && SystemClock.uptimeMillis()<deadline) {
            runOnMainSync {
                val view=opening?.window?.decorView ?: return@runOnMainSync
                if(!view.isShown || !view.isLaidOut || !view.hasWindowFocus())return@runOnMainSync
                armed=true
                if(android.os.Build.VERSION.SDK_INT>=29 && view.isHardwareAccelerated) {
                    view.viewTreeObserver.registerFrameCommitCallback { frame.countDown() }
                    view.invalidate()
                } else view.postOnAnimation { view.postOnAnimation { frame.countDown() } }
            }
            if(!armed)SystemClock.sleep(16)
        }
        check(armed && frame.await((deadline-SystemClock.uptimeMillis()).coerceAtLeast(0L),
            java.util.concurrent.TimeUnit.MILLISECONDS)) { "Opening window never committed a focused frame" }
    }
    private fun startAtTitle(label:String,seed:Long) {
        check(BuildConfig.RIVER_REPORT && resumed==null)
        val intent=checkNotNull(targetContext.packageManager.getLaunchIntentForPackage(targetContext.packageName))
        check(intent.component?.className==AwakeningActivity::class.java.name)
        runOnMainSync { targetContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        val deadline=SystemClock.uptimeMillis()+16000
        while(find("New expedition")==null && SystemClock.uptimeMillis()<deadline) {
            if(find("Skip cinematic")!=null) {
                // Sample the launch surface before skipping, including on
                // software decoders that have yet to return a frame.
                awaitOpeningWindow(deadline)
                captureFrame("create-opening.png",deadline)
                if(find("Skip cinematic")!=null) dialogAction("Skip cinematic")
                break
            }
            SystemClock.sleep(80)
        }
        target("New expedition")
        capture("create-title.png")
        dialogAction("New expedition")
        openFixturePlanner(1)
        scrollDialogTo(label)
        dialogAction(label)
        target("Overdrive · living expedition")
        check(target(seed.toString()).isEditable)
        capture("create-1.png")
        dialogAction("Create")
        target("World 1 is ready")
        target("Continental · Overdrive")
        dialogAction("Enter expedition")
        val stop=SystemClock.uptimeMillis()+20000
        while(resumed==null && SystemClock.uptimeMillis()<stop) SystemClock.sleep(50)
        check(resumed!=null)
        waitForVulkanInputWitness()
        val slots=riverSlots()
        check(!File(targetContext.filesDir,slots[0].basename).exists())
        val header=java.nio.ByteBuffer.wrap(File(targetContext.filesDir,slots[1].basename).readBytes())
        check(header.int==0x56504331 && header.getShort(6).toInt()==4 && header.getLong(24)==seed &&
            header.get(32).toInt()==0 && header.get(33).toInt()=='C'.code)
        waitForStableDock()
        waitForVulkanInputWitness()
        capture("create-title-field.png")
        checkpoint("title-to-vulkan-overdrive-$seed")
    }

    private fun createRiverSiblings(seed:Long, watershed:Boolean=false, reeds:Boolean=false, overdrive:Boolean=false, pool:Boolean=false) {
        val revision=if(overdrive)4 else 3
        val selector=if(overdrive)"Overdrive" else "Watershed"
        check(targetContext.packageName=="com.shamelessabyss.vesperwake.qa.river" ||
            (watershed && targetContext.packageName=="com.shamelessabyss.vesperwake.qa.horizon"))
        val slots=riverSlots()
        check(slots.drop(1).none { File(targetContext.filesDir,it.basename).exists() })
        val storage=targetContext.getSharedPreferences("vesper_worlds_v1", Context.MODE_PRIVATE)
        val title=overdrive && !watershed
        if(title) startAtTitle("Moonfir Grove",seed) else launch()
        var opening:Opening?=if(title)settledOpening(seed) else null
        val samples=if(pool) longArrayOf(0,22001,22195,22236) else if(reeds) longArrayOf(0,9,36,86) else longArrayOf(0,918812830,-1920078143,56647743)
        for(n in (if(title)listOf(2,3,1) else listOf(1,2,3,1))) {
            waitForVulkanInputWitness()
            val before=checkNotNull(resumed)
            val surface=descriptiveView("Vesperwake world")
            val box=Rect()
            runOnMainSync { check(surface.getGlobalVisibleRect(box)) }
            pointTap(PointF(box.right-28f,box.top+28f))
            target("Resume expedition")
            dialogAction("Worlds")
            val create=!File(targetContext.filesDir,slots[n].basename).exists()
            dialogAction(if(create)"World $n · empty" else "World $n · Continental")
            if(create) {
                openFixturePlanner(n)
                enterSignedSeed(if(watershed)samples[n] else seed)
                if(n!=3 || watershed) {
                    dialogAction("Continental generator")
                    dialogAction("Medium")
                    dialogAction("Tiny")
                    target("Tiny")
                    if(watershed || overdrive) {
                        scrollDialogTo(selector)
                        dialogAction(selector)
                        val until=SystemClock.uptimeMillis()+2500
                        while(SystemClock.uptimeMillis()<until && find(if(overdrive) "Overdrive · fault" else "Watershed · new")?.isChecked!=true)
                            SystemClock.sleep(25)
                        check(target(if(overdrive) "Overdrive · fault" else "Watershed · new").isChecked)
                        if(overdrive) {
                            scrollDialogTo("QA · replay original")
                            dialogAction("QA · replay original")
                        }
                        uiAutomation.waitForIdle(150,2000)
                    }
                }
                capture("create-$n.png")
                dialogAction("Create")
            }
            val end=SystemClock.uptimeMillis()+30000
            while(SystemClock.uptimeMillis()<end &&
                (resumed==null || resumed===before || storage.getString("active",null)!=slots[n].name)) {
                SystemClock.sleep(60)
            }
            check(resumed!=null && resumed!==before && storage.getString("active",null)==slots[n].name)
            waitForVulkanInputWitness()
            val data=File(targetContext.filesDir,slots[n].basename).readBytes()
            val b=java.nio.ByteBuffer.wrap(data)
            if(watershed) {
                check(b.getInt(0)==0x56504331 && b.getShort(6).toInt()==revision && b.get(33).toInt()==(if(overdrive)'C' else 'W').code && b.getLong(24)==samples[n] && b.get(32).toInt()==0)
                val name="switch-watershed-"+n
                val initial=b.getDouble(54)
                if(create) {
                    waitForStableDock()
                    waitForVulkanInputWitness()
                    capture("$name-to-start.png")
                    if(reeds) {
                        repeat(10) { j ->
                            capture("$name-bank-$j.png")
                            SystemClock.sleep(110)
                        }
                    }
                    val startProof=if(pool && n==1) riverReport("before",data) else null
                    val cut=if(pool && n==1) {
                        WaterJourney(this,descriptiveView("Vesperwake world"),
                            inputFloor(),Bundle()).breach(samples[n])
                        null
                    } else if(overdrive && n==1) {
                        overdriveMoveTile(samples[n])
                        null
                    } else if(reeds && n<=2) {
                        WaterJourney(this,descriptiveView("Vesperwake world"),
                            inputFloor(),Bundle()).reapBank(samples[n])
                    } else {
                        dualThumbWalk()
                        null
                    }
                    capture("$name-walk.png")
                    val field=fieldRect()
                    pointTap(PointF(field.right-28f,field.top+28f))
                    target("Resume expedition")
                    // The full-width "Save & Return" is shallower in the
                    // accessibility tree than the Save button beside Resume.
                    val save=checkNotNull(find("Save",exact=true))
                    check(save.isEnabled && save.isClickable)
                    val hit=Rect()
                    save.getBoundsInScreen(hit)
                    capture("$name-menu.png")
                    pointTap(PointF(hit.exactCenterX(),hit.exactCenterY()))
                    try { target("Saved and verified.") }
                    finally { capture("$name-receipt.png") }
                    val fresh=java.nio.ByteBuffer.wrap(File(targetContext.filesDir,slots[n].basename).readBytes())
                    check(fresh.getLong(24)==samples[n] && fresh.getShort(6).toInt()==revision)
                    if(pool && n==1) checkPool(fresh) else if(overdrive && n==1) checkOverdriveSave(fresh)
                    if(startProof!=null) {
                        val before=startProof.getJSONObject("world")
                        val after=riverReport("after",fresh.array()).getJSONObject("world")
                        for(key in listOf("ticks","terrain_epoch","sampled","reused","light_nodes","light_patches")) {
                            check(after.getLong(key)>before.getLong(key)) { "No change in $key" }
                        }
                        check(after.getString("world_id")==before.getString("world_id"))
                        check(after.getLong("last_commit_crc32")!=before.getLong("last_commit_crc32"))
                        check(before.getInt("flow_cells")==0 && after.getInt("flow_cells")>0)
                        checkpoint("verified-qa-report-counter-changes")
                    }
                    if(cut!=null) {
                        checkCut(fresh,cut)
                        File(targetContext.filesDir,"$name-cut.txt").writeText("${cut.first} ${cut.second}")
                    }
                    File(targetContext.filesDir,"$name.tsv").writeText("seed\tprofile\tfrom_x\tto_x\ty\tmanual save verified\n"+
                        "${samples[n]}\t$revision\t$initial\t${fresh.getDouble(54)}\t${fresh.getDouble(62)}\tyes\n")
                    dialogAction("Resume expedition")
                } else {
                    // A submitted SurfaceView frame can precede removal of
                    // the activity's recovery layer by several compositor frames.
                    waitForStableDock()
                    waitForVulkanInputWitness()
                    capture("$name-to-return.png")
                }
            } else if(n!=3) {
                check(b.int==0x56504331 && b.getLong(24)==seed && b.get(32).toInt()==0)
                if(overdrive) {
                    check(b.getShort(6).toInt()==4 && b.get(33).toInt()=='C'.code)
                    val read=settledOpening(seed)
                    val crc=java.util.zip.CRC32().apply { update(read.beds.toByteArray()) }.value
                    checkpoint("bank-$n-x-${read.x}-y-${read.y}-beds-$crc-header-y-${b.getDouble(62)}")
                    if(opening==null) opening=read else check(opening==read) { "Grounded twins disagree on position or strata" }
                    if(n==2) {
                        val twin=java.nio.ByteBuffer.wrap(File(targetContext.filesDir,slots[1].basename).readBytes())
                        check(twin.getLong(8)!=b.getLong(8) || twin.getLong(16)!=b.getLong(16))
                        check(twin.getDouble(54)==b.getDouble(54))
                        checkpoint("independent-overdrive-starts")
                    }
                }
            }
            else check(b.int==0x56535052 && b.getLong(8)==seed)
            checkpoint("opened "+slots[n].displayName)
        }
    }

    private fun verifyWorldSlots() {
        val original="vesperwake-world-v1.bin"
        val second="vesperwake-world-slot-1.bin"
        val chosen=-237_019L
        check(!File(targetContext.filesDir,second).exists()) { "World 1 scenario needs fresh app data" }
        launch(); button("Jump"); dualThumbWalk()
        parkAndFenceSlotWorld()
        val baseline=awaitSlot(original,"original after actual movement") { it.x-Sandbox.begin(it.seed).x > .65 }
        check(baseline.world.seed!=chosen)
        checkpoint("slot-original-decoded")
        launch(); worlds()
        target("Original world · seed ${baseline.world.seed} · active")
        val old=checkNotNull(resumed)
        dialogAction("World 1 · empty"); openFixturePlanner(1); enterSignedSeed(chosen); dialogAction("Create")
        switchObserved(old,"ONE")
        val fresh=awaitSlot(second,"chosen signed world") { it.seed==chosen }
        check(fresh.world.x==Sandbox.begin(chosen).x)
        worlds(); target("World 1 · seed $chosen · active"); dismissDialog("Expeditions","Survey")
        val parked=awaitSlot(original,"parked original after switch") {
            it.seed==baseline.world.seed && it.x==baseline.world.x
        }
        checkpoint("slot-new-signed-seed-decoded")
        dualThumbWalk()
        parkAndFenceSlotWorld()
        val moved=awaitSlot(second,"second world after actual movement") { it.seed==chosen && it.x-fresh.world.x > .65 }
        check(decoded(original)?.bytes?.contentEquals(parked.bytes)==true) { "Second world changed original save bytes" }
        checkpoint("slot-independent-movement-original-byte-identical")
        launch(); worlds(); target("World 1 · seed $chosen · active")
        val one=checkNotNull(resumed)
        dialogAction("Original world · seed ${parked.world.seed}")
        switchObserved(one,"LEGACY")
        val retained=awaitSlot(second,"retained World 1") { it.seed==chosen && it.x==moved.world.x }
        check(retained.world.x!=fresh.world.x)
        worlds()
        target("Original world · seed ${parked.world.seed} · active")
        target("World 1 · seed $chosen")
        check(decoded(original)?.world?.seed==parked.world.seed && decoded(original)?.world?.x==parked.world.x)
        capture("genesis-world-slots.png")
        checkpoint("slot-switch-back-both-saves-verified")
        verifyWorldLibrary(retained)
    }

    /** Continue from the actually moved, parked World 1. All edits and copies
     * go through visible menu actions. Only read the save files for evidence. */
    private fun verifyWorldLibrary(source:SavedSlot) {
        val seed=source.world.seed
        val name="Copper Dawn"
        fun row(n:Int)="World $n · seed $seed"
        fun sameBytes(n:Int) {
            check(decoded("vesperwake-world-slot-$n.bin")?.bytes?.contentEquals(source.bytes)==true) {
                "World $n differs from the parked save"
            }
        }
        fun confirm(label:String) {
            // The prompt title contains the same verb as its positive button.
            val item=checkNotNull(find(label,true) ?: find(label.uppercase(),true))
            check(item.isEnabled && item.isClickable && item.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        fun search(query:String) {
            dialogAction("Search")
            target("Find a world")
            if(query.isEmpty())dialogAction("Clear")
            else {
                enterEditor("Search worlds by name, number or seed",query)
                dialogAction("Apply")
            }
        }
        // Use the visible row returned by the scroll. Walking the entire
        // accessibility tree a second time can outlive the dialog frame.
        for(n in 2..7) {
            dialogAction("Manage")
            target("Done")
            dialogAction(row(n-1))
            dialogAction("Duplicate saved Classic world",scrollDialogTo("Duplicate saved Classic world"))
            target("Copy the last saved Classic world, seed $seed, into World $n?")
            confirm("Duplicate")
            target(row(n))
            sameBytes(n)
        }
        search(seed.toString())
        target(row(1))
        check(find("Original world")==null)
        search("")
        target("Original world")
        dialogAction("Next page · 2 of 2",scrollDialogTo("Next page · 2 of 2"))
        target(row(7))
        target("Previous page · 1 of 2")
        checkpoint("library-signed-seed-search-and-second-page")
        dialogAction("Manage")
        target("Done")
        dialogAction(row(7))
        dialogAction("Rename")
        enterEditor("World name",name)
        dialogAction("Save")
        val renamed="World 7 · $name · seed $seed"
        dialogAction(renamed)
        dialogAction("Copy seed")
        target("Rename")
        runOnMainSync {
            val clipboard=targetContext.getSystemService(android.content.ClipboardManager::class.java)
            check(clipboard?.primaryClip?.getItemAt(0)?.text?.toString()==seed.toString())
        }
        dialogAction("Move to Recently deleted",scrollDialogTo("Move to Recently deleted"))
        target("World 7 · $name\nSeed $seed")
        confirm("Move")
        target("World 8 · empty")
        check(find("World 7 ·")==null)
        sameBytes(7)
        checkpoint("library-renamed-copied-seed-and-removed-without-slot-reuse")
        dismissDialog("Manage worlds","Jump")
        launch()
        worlds()
        dialogAction("Manage")
        dialogAction("Recently deleted")
        dialogAction(renamed)
        dialogAction("Restore to worlds")
        target("Manage worlds")
        target(row(1))
        search(name)
        target(renamed)
        check(find(row(1))==null)
        dialogAction("Done")
        target("Expeditions")
        val old=checkNotNull(resumed)
        sameBytes(7)
        dialogAction(renamed)
        switchObserved(old,"SLOT_7")
        waitForVulkanInputWitness()
        SystemClock.sleep(750)
        parkAndFenceSlotWorld()
        awaitSlot("vesperwake-world-slot-7.bin","restored world pose") {
            it.seed==seed && it.x==source.world.x && it.clockTicks>source.world.clockTicks
        }
        launch()
        worlds()
        search(name)
        check(!target("$renamed · active").isEnabled)
        for(n in 1..6)sameBytes(n)
        capture("genesis-world-library.png")
        checkpoint("library-restored-reopened-slot-7-pose-and-six-identical-siblings")
    }
    private fun verifyRecoveryCopyMenu() {
        check(BuildConfig.DEBUG)
        check(expeditionRowActionable(active=true,readOnly=true,debug=true))
        check(!expeditionRowActionable(active=true,readOnly=true,debug=false))
        val source=com.shamelessabyss.vesperwake.core.WorldSlot.ONE
        val dest=com.shamelessabyss.vesperwake.core.WorldSlot.TWO
        val files=targetContext.filesDir
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        check(!prefs.contains("active")) { "Recovery smoke needs disposable, fresh app state" }
        for(slot in listOf(source,dest)) for(suffix in listOf("",".bak",".new")) {
            check(!File(files,slot.basename+suffix).exists())
        }
        val preserved=Sandbox.begin(-19).also { w->repeat(24){w.tick()} }.encode()
        val damaged=preserved.copyOf().apply { this[16]=(this[16].toInt() xor 9).toByte() }
        val p=File(files,source.basename)
        val b=File(files,source.basename+".bak")
        java.nio.file.Files.write(p.toPath(),damaged,java.nio.file.StandardOpenOption.CREATE_NEW)
        java.nio.file.Files.write(b.toPath(),preserved,java.nio.file.StandardOpenOption.CREATE_NEW)
        fun filesStillOriginal()=p.readBytes().contentEquals(damaged) && b.readBytes().contentEquals(preserved)
        launch(); button("Jump"); worlds()
        dialogAction("World 1 · seed -19, read-only"); target("Opened a valid backup")
        dialogAction("Copy to empty slot"); target("Choose an empty slot"); dialogAction("World 2")
        target("Confirm playable copy"); target("committed backup")
        check(!File(files,dest.basename).exists() && filesStillOriginal())
        dialogAction("Make copy"); target("Playable copy created")
        val copy=checkNotNull(decoded(dest.basename))
        check(copy.bytes.contentEquals(preserved) && copy.world.seed==-19L && filesStillOriginal())
        check(!prefs.contains("active"))
        capture("genesis-recovery-copy.png")
        checkpoint("recovered-copy-exact-source-held-and-not-self-activated")
    }

    internal class TouchSession(private val send:(MotionEvent)->Boolean):AutoCloseable {
        private data class Pointer(val id:Int,val x:Float,val y:Float)
        private val ordered=ArrayList<Pointer>(4)
        private var started=0L
        fun down(id:Int,x:Float,y:Float) {
            require(id in 0..31 && ordered.none { it.id==id } && ordered.size<4)
            if(ordered.isEmpty()) started=SystemClock.uptimeMillis()
            ordered.add(Pointer(id,x,y))
            emit(if(ordered.size==1) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN,ordered.lastIndex)
        }
        fun move(vararg positions:Pair<Int,Pair<Float,Float>>) {
            require(ordered.isNotEmpty())
            for((id,pos) in positions) {
                val i=ordered.indexOfFirst { it.id==id }
                require(i>=0); ordered[i]=Pointer(id,pos.first,pos.second)
            }
            emit(MotionEvent.ACTION_MOVE,0)
        }
        fun up(id:Int) {
            val i=ordered.indexOfFirst { it.id==id }; require(i>=0)
            emit(if(ordered.size==1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP,i)
            ordered.removeAt(i)
        }
        private fun emit(mask:Int,index:Int) {
            val props=Array(ordered.size){i->MotionEvent.PointerProperties().apply{id=ordered[i].id;toolType=MotionEvent.TOOL_TYPE_FINGER}}
            val coords=Array(ordered.size){i->MotionEvent.PointerCoords().apply{x=ordered[i].x;y=ordered[i].y;pressure=1f;size=.08f}}
            val event=MotionEvent.obtain(started,SystemClock.uptimeMillis(),mask or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                ordered.size,props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
            try { check(send(event)) { "Gesture injection was refused: $mask/$index" } }
            finally { event.recycle() }
        }
        override fun close(){if(ordered.isNotEmpty())try{emit(MotionEvent.ACTION_CANCEL,0)}finally{ordered.clear()}}
    }
    private fun explorationViewport(phase:String) {
        if(phase=="begin") verifyExplorationViewportBuckets()
        val surface=descriptiveView("Vesperwake world")
        runOnMainSync {
            val rect=Rect()
            check(surface.isShown && surface.isAttachedToWindow && surface.isLaidOut &&
                surface.hasWindowFocus() && surface.getLocalVisibleRect(rect)) {
                "No visible focused gameplay viewport for $phase"
            }
            val config=surface.resources.configuration
            val witness=ExplorationViewport(rect.width(),rect.height(),config.smallestScreenWidthDp,
                surface.resources.displayMetrics.densityDpi)
            check(witness.supports(geometry)) {
                "Expected $geometry exploration viewport; measured ${witness.checkpoint(phase)}"
            }
            checkpoint(witness.checkpoint(phase))
        }
    }
    private fun fieldRect():Rect {
        val view=descriptiveView("Vesperwake world")
        var r:Rect?=null
        runOnMainSync {
            val rect=Rect(); val where=IntArray(2)
            check(view.isLaidOut && view.hasWindowFocus() && view.getLocalVisibleRect(rect))
            view.getLocationOnScreen(where); rect.offset(where[0],where[1]); r=rect
        }
        return requireNotNull(r)
    }
    private fun requireRendered(why:String,match:(DoubleArray)->Boolean):DoubleArray {
        val view=descriptiveView("Vesperwake world")
        var last:DoubleArray?=null
        repeat(60) {
            runOnMainSync { last=(view.tag as? DoubleArray)?.copyOf() }
            val s=last
            if(s!=null && s.size==9 && match(s)) return s
            SystemClock.sleep(90)
        }
        error("No rendered input witness: $why; last=${last?.contentToString()}")
    }
    private fun settingsRow(label:String):AccessibilityNodeInfo {
        repeat(12) {
            val root=uiAutomation.rootInActiveWindow
            val q=ArrayDeque<AccessibilityNodeInfo>()
            if(root?.packageName?.toString()==targetContext.packageName) q.add(root)
            var scroll:AccessibilityNodeInfo?=null; var count=0
            while(q.isNotEmpty() && count++<384) {
                val node=q.removeFirst()
                if(node.isVisibleToUser && node.isCheckable &&
                    (node.text?.toString()==label || node.contentDescription?.toString()==label)) return node
                if(node.isVisibleToUser && node.isScrollable &&
                    node.actionList.any { it.id==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }) scroll=node
                for(i in 0 until node.childCount.coerceAtMost(48)) node.getChild(i)?.let { q.add(it) }
            }
            if(scroll!=null) check(scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) { "No further options before $label" }
            SystemClock.sleep(140)
        }
        error("No visible checkable option: $label")
    }
    private fun assertOption(label:String,mutate:Boolean,expected:Boolean=true) {
        val choice=settingsRow(label)
        if(choice.isChecked==expected) return
        check(mutate && choice.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Unexpected option state: $label, expected $expected" }
        repeat(20) {
            if(settingsRow(label).isChecked==expected) return
            SystemClock.sleep(80)
        }
        error("Option did not change to $expected: $label")
    }
    private fun openControls() {
        waitForStableDock()
        touch("Pause"); target("Expedition paused")
        dialogAction("Controls"); target("Mobile controls")
    }
    private fun verifyWeatherMotionPreference() {
        val isQemu=android.os.ParcelFileDescriptor.AutoCloseInputStream(
            uiAutomation.executeShellCommand("getprop ro.kernel.qemu")).use { it.readBytes().decodeToString().trim()=="1" }
        check(BuildConfig.DEBUG && isQemu &&
            targetContext.getSharedPreferences("vesper_controls_v1",Context.MODE_PRIVATE).all.isEmpty() &&
            checkNotNull(targetContext.filesDir.list()).none { name ->
                com.shamelessabyss.vesperwake.core.WorldSlot.entries.any { name.startsWith(it.basename) }
            }) { "Fresh disposable DEBUG Android required" }
        val label="Reduce weather motion"
        launch(); button("Pause"); openControls()
        check(!settingsRow(label).isChecked)
        assertOption(label,true)
        dialogAction("Apply"); button("Pause")
        val old=checkNotNull(resumed)
        runOnMainSync { old.recreate() }
        repeat(60) { if(resumed===old || resumed==null) SystemClock.sleep(100) }
        check(resumed!==old && resumed!=null)
        button("Pause"); openControls()
        assertOption(label,false)
        dialogAction("Defaults"); button("Pause"); openControls()
        check(!settingsRow(label).isChecked)
        dismissDialog("Mobile controls","Pause")
    }

    private fun verifyOptionalInput() {
        // Stick-jump is enabled on a fresh profile; a manual Jump button
        // intentionally does not exist until the player chooses the opt-out.
        launch(); button("Pause")
        runOnMainSync {
            verifyControlsSliderSpeech(checkNotNull(resumed))
            verifyPersistedAutoMineChoice(checkNotNull(resumed))
            verifyControlsVisibilityPreset(checkNotNull(resumed))
        }
        val autoMineLabel="Auto-mine with aim stick (off: aim only; hold Use to mine)"
        val stickJumpLabel="Upward move-stick jump (off: manual Jump button)"
        // The ordinary debug package starts with the same defaults as production.
        // Save a real opt-out through the editor, not an internal preferences override.
        check(ControlStore(targetContext).read().stickJump)
        openControls()
        assertOption("Pinch to zoom",true)
        assertOption("Upper screen camera peek",true)
        assertOption(autoMineLabel,false)
        assertOption(autoMineLabel,true,expected=false)
        assertOption(stickJumpLabel,true,expected=false)
        dialogAction("Apply"); button("Jump"); button("Use")
        val beforeRecreate=checkNotNull(resumed)
        runOnMainSync { beforeRecreate.recreate() }
        for(i in 0 until 70) { if(resumed!=null && resumed!==beforeRecreate) break; SystemClock.sleep(100) }
        check(resumed!=null && resumed!==beforeRecreate) { "Controls scenario Activity did not recreate" }
        button("Jump"); openControls()
        assertOption("Pinch to zoom",false)
        assertOption("Upper screen camera peek",false)
        assertOption(autoMineLabel,false,expected=false)
        assertOption(stickJumpLabel,false,expected=false)
        dismissDialog("Mobile controls","Jump")
        checkpoint("settings-persisted-after-recreation")
        val file="vesperwake-world-v1.bin"
        runOnMainSync { checkNotNull(resumed).moveTaskToBack(true) }
        val saved=awaitSlot(file,"before optional gestures") { it.clockTicks>0 }.world
        launch(); button("Jump")
        fun neutral(s:DoubleArray)=s[6]==0.0 && s[7]==0.0 && s[8]==0.0
        val initial=requireRendered("fresh neutral viewport") { it[4]>saved.clockTicks && it[1]==0.0 && it[2]==0.0 && neutral(it) }
        val b=fieldRect(); val w=b.width().toFloat(); val h=b.height().toFloat()
        fun pt(x:Float,y:Float)=Pair(b.left+w*x,b.top+h*y)
        fun TouchSession.place(id:Int,p:Pair<Float,Float>)=down(id,p.first,p.second)
        fun session()=TouchSession { uiAutomation.injectInputEvent(it,true) }
        session().use { touch ->
            // Begin near the center, well above the former fixed activation region.
            val pilot=pt(.38f,.35f)
            val aim=pt(.64f,.35f)
            touch.place(5,pilot)
            touch.place(12,aim)
            touch.move(12 to pt(.64f,.48f))
            val aimed=requireRendered("upper aim half deflects without mining after explicit opt-out") {
                it[4]>initial[4] && it[6]==0.0 && it[7]==1.0 && it[8]==0.0
            }
            requireRendered("deflected aim remains manual for twelve ticks") {
                it[4]>=aimed[4]+12 && it[6]==0.0 && it[7]==1.0 && it[8]==0.0
            }
            touch.up(12); touch.up(5)
            requireRendered("manual aim release resets controls") { it[4]>aimed[4] && neutral(it) }
        }
        checkpoint("full-side-floating-aim-with-persisted-auto-mine-opt-out")
        session().use { touch ->
            // Both gameplay roles own their half before an optional third finger
            // can request camera peek. The spare gesture must not steal either stick.
            touch.place(5,pt(.39f,.28f)); touch.place(12,pt(.63f,.28f))
            touch.place(19,pt(.32f,.30f)); touch.move(19 to pt(.50f,.38f))
            val peek=requireRendered("spare upper drag changes camera without claiming gameplay action") {
                it[4]>initial[4] && (it[1]!=0.0||it[2]!=0.0) && neutral(it)
            }
            capture("optional-camera-peek.png")
            touch.up(19); touch.up(12); touch.up(5)
            requireRendered("peek release recentered") { it[4]>peek[4] && it[1]==0.0 && it[2]==0.0 && neutral(it) }
        }
        checkpoint("camera-peek-visible-and-recentered")
        val zoomed=session().use { touch ->
            touch.place(5,pt(.15f,.29f)); touch.place(12,pt(.85f,.29f))
            touch.place(19,pt(.40f,.29f)); touch.place(20,pt(.60f,.29f))
            touch.move(19 to pt(.24f,.29f),20 to pt(.76f,.29f))
            val spread=requireRendered("larger drawn units from two upper fingers") {
                it[0]>initial[0]*1.10 && it[3]<initial[3] && it[1]==0.0 && it[2]==0.0 && neutral(it)
            }
            touch.up(19); touch.up(20); touch.up(5); touch.up(12)
            requireRendered("pinch retained without stuck controls") { it[4]>spread[4] && it[0]==spread[0] && neutral(it) }
                .also { capture("optional-pinch-zoom.png") }
        }
        checkpoint("pinch-visible-and-retained")
        runOnMainSync { checkNotNull(resumed).moveTaskToBack(true) }
        val unchanged=awaitSlot(file,"after optional gestures") {
            it.clockTicks>=zoomed[4] && it.clockTicks>saved.clockTicks
        }.world
        check(unchanged.seed==saved.seed && unchanged.x==saved.x) { "Camera-only input moved the player" }
        for(tile in com.shamelessabyss.vesperwake.core.Tile.entries)
            check(unchanged.count(tile)==saved.count(tile)) { "Camera-only input changed $tile inventory" }
        val tx=kotlin.math.floor(saved.x).toInt(); val ty=kotlin.math.floor(saved.y).toInt()
        for(dx in -6..6) for(dy in -6..6)
            check(unchanged.tile(tx+dx,ty+dy)==saved.tile(tx+dx,ty+dy)) { "Camera-only input changed nearby terrain" }
        checkpoint("camera-gestures-did-not-edit-save")
        launch(); waitForStableDock()
        // The toolbar can settle while the new Vulkan surface is still
        // starting. Field rejects DOWN until proof, and a later MOVE cannot
        // acquire that lost pointer. Require this reopened world to advance.
        waitForVulkanInputWitness()
        val ready=requireRendered("fresh neutral viewport before modal movement") {
            it[4]>unchanged.clockTicks && it[1]==0.0 && it[2]==0.0 && neutral(it)
        }
        val visible=fieldRect(); val y=visible.top+.72f*visible.height()
        val x=visible.left+.17f*visible.width(); val step=visible.width()*.13f
        val pause=button("Pause")
        session().use { touch ->
            touch.down(3,x,y); touch.move(3 to (x+step to y))
            requireRendered("movement before modal") {
                it[4]>ready[4] && it[6]>0 && it[7]==0.0 && it[8]==0.0
            }
            touch.down(15,pause.x,pause.y); touch.up(15)
            target("Expedition paused"); dialogAction("Controls")
            target("Mobile controls"); touch.up(3)
            dismissDialog("Mobile controls","Jump")
        }
        val stopped=requireRendered("modal cleared held movement") { neutral(it) }
        val later=requireRendered("no movement across simulation ticks") { it[4]>=stopped[4]+12 && neutral(it) }
        check(later[5]==stopped[5]) { "Player drift after modal canceled input" }
        checkpoint("modal-canceled-held-input")
    }
    private fun verifyToolbarCrossing() {
        launch(); button("Jump")
        waitForStableDock()
        waitForVulkanInputWitness()
        val rect=fieldRect()
        val upperY=rect.top+rect.height()*.18f
        val left=rect.left+rect.width()*.17f; val right=rect.left+rect.width()*.83f
        TouchSession { uiAutomation.injectInputEvent(it,true) }.use { touch ->
            touch.down(5,left,upperY); touch.down(12,right,upperY)
            touch.move(5 to (left+rect.width()*.08f to upperY),12 to (right-rect.width()*.08f to upperY))
            requireRendered("touch anywhere in upper halves starts left movement and right aim") { it[6]>0.0 && it[7]==1.0 }
            touch.move(5 to (rect.left+rect.width()*.72f to upperY),12 to (rect.left+rect.width()*.28f to upperY))
            requireRendered("moving fingers across center cannot exchange their latched roles") { it[6]>0.0 && it[7]==1.0 }
            touch.up(12); touch.up(5)
        }
        requireRendered("upper-screen controls release to neutral") { it[6]==0.0 && it[7]==0.0 && it[8]==0.0 }
        val tray=descriptiveView("Vesperwake inventory hotbar")
        val loc=IntArray(2)
        runOnMainSync { tray.getLocationOnScreen(loc) }
        val gapTrace=java.util.concurrent.atomic.AtomicIntegerArray(3)
        val dock=checkNotNull(tray.parent as? ViewGroup)
        val gap=PointF()
        runOnMainSync {
            val bounds=Rect()
            val trayBounds=Rect()
            check(dock.getGlobalVisibleRect(bounds) && tray.getGlobalVisibleRect(trayBounds))
            check(dock.paddingLeft>1)
            gap.set(bounds.left+dock.paddingLeft*.5f,trayBounds.exactCenterY())
            check(bounds.contains(gap.x.toInt(),gap.y.toInt()))
            check((0 until dock.childCount).none { index ->
                val childBounds=Rect()
                dock.getChildAt(index).getGlobalVisibleRect(childBounds) &&
                    childBounds.contains(gap.x.toInt(),gap.y.toInt())
            }) { "Dock padding witness overlapped a child control" }
            dock.setTag(R.id.vesper_dock_gap_proof,gapTrace)
        }
        try {
            val beforeGap=requireRendered("before fresh dock-padding contact"){it[6]==0.0 && it[7]==0.0 && it[8]==0.0}
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { touch ->
                touch.down(31,gap.x,gap.y)
                touch.move(31 to (left to upperY))
                requireRendered("dock retains a fresh padding pointer dragged into world") {
                    it[4]>beforeGap[4]+2 && it[6]==0.0 && it[7]==0.0 && it[8]==0.0
                }
                touch.up(31)
            }
            check(gapTrace.get(0)==1 && gapTrace.get(1)>=1 && gapTrace.get(2)==1) {
                "Native dock did not own the padding stream: ${gapTrace.get(0)},${gapTrace.get(1)},${gapTrace.get(2)}"
            }
            check(find("Fieldwork")==null)
        } finally {
            runOnMainSync { dock.setTag(R.id.vesper_dock_gap_proof,null) }
        }
        checkpoint("fresh-dock-padding-gesture-owned-by-dock-not-world")
        val gripY=loc[1]-24f
        check(gripY>rect.top+rect.height()*.60f) { "Fixture is not a playable lower thumb area" }
        val l=rect.left+rect.width()*.17f; val r=rect.left+rect.width()*.83f
        val craft=button("Craft"); val use=button("Use")
        val seen=AtomicBoolean(false)
        val before=requireRendered("toolbar baseline") { it[4]>0 && it[6]==0.0 && it[7]==0.0 }
        TouchSession { uiAutomation.injectInputEvent(it,true) }.use { touch ->
            touch.down(3,l,gripY); touch.down(14,r,gripY)
            touch.move(3 to (l+rect.width()*.13f to gripY),14 to (r-rect.width()*.09f to gripY+6f))
            witnessThumb(true,true,seen)
            touch.move(3 to (use.x to use.y)) // Existing thumb moved over Use; not a new contact.
            requireRendered("aim stays active across the dock without Use") { it[4]>before[4]+3 && it[7]==1.0 && it[8]==0.0 }
            touch.move(3 to (craft.x to craft.y))
            check(find("Fieldwork")==null) { "Existing world drag opened Craft" }
            touch.up(3)
            witnessThumb(false,true,seen)
            requireRendered("only Aim remains after movement thumb lifted over Craft") { it[7]==1.0 && it[8]==0.0 }
            touch.down(19,craft.x,craft.y); touch.up(19) // Fresh contact belongs to the actual button.
            target("Fieldwork")
            touch.up(14)
            dismissDialog("Fieldwork","Jump")
        }
        requireRendered("neutral after the deliberate panel") { it[6]==0.0 && it[7]==0.0 && it[8]==0.0 }
        runOnMainSync { checkNotNull(resumed).moveTaskToBack(true) }
        val saved=awaitSlot("vesperwake-world-v1.bin","toolbar-only fixture") { it.clockTicks>before[4] }.world
        check(saved.count(com.shamelessabyss.vesperwake.core.Tile.EARTH)==0 &&
            saved.count(com.shamelessabyss.vesperwake.core.Tile.MOSS)==0 &&
            saved.count(com.shamelessabyss.vesperwake.core.Tile.STONE)==0 &&
            saved.count(com.shamelessabyss.vesperwake.core.Tile.LUMEN)==0) { "Toolbar crossing triggered mining" }
        checkpoint("dock-crossing-retained-aim-without-mining")
    }
    private fun verifyPrismaRuntime() {
        val profile=ControlStore(targetContext).read()
        check(profile.autoMine && profile.stickJump) { "Prisma scenario needs untouched new-player defaults" }
        val file=File(targetContext.filesDir,"vesperwake-world-v1.bin")
        check(!file.exists()) { "Prisma fixture requires a fresh disposable application" }
        val natural=Sandbox.begin(8L)
        repeat(20) { natural.tick() }
        file.writeBytes(natural.encode())
        check(targetContext.getSharedPreferences("vesper_audio",Context.MODE_PRIVATE)
            .getBoolean("cues_enabled",true))
        launch(); button("Craft"); button("Guard"); button("Pause"); button("Cycle tool")
        waitForVulkanInputWitness()
        val proof=java.util.concurrent.atomic.AtomicReference<DrawnPrisma>()
        // Resolve the View outside runOnMainSync: descriptiveView itself calls main.
        val firstField=descriptiveView("Vesperwake world")
        runOnMainSync { verifyPrismaTouchRoomCallbacks(firstField,profile) }
        // The action pad now includes two visible glyphs. Verify distinct
        // accessibility targets and keep the text-free field invariant.
        val jumpGlyph=button("Jump")
        val useGlyph=button("Use")
        check(jumpGlyph!=useGlyph)
        runOnMainSync {
            firstField.setTag(R.id.vesper_prisma_proof,proof)
            val q=ArrayDeque<View>(); q.add(checkNotNull(resumed).window.decorView)
            while(q.isNotEmpty()) {
                val v=q.removeFirst()
                if(v is Button && v.isShown) {
                    val action=v.contentDescription?.toString()
                    check(action !in listOf("Sound","Info"))
                    if(action=="Jump" || action=="Use"){
                        val hit=Rect()
                        check(v.getGlobalVisibleRect(hit) && !hit.isEmpty && v.isEnabled)
                    }
                    check(v.text.toString() !in listOf("Jump","Use","Craft","Survey","Info","Sound","Guard"))
                }
                if(v is ViewGroup) for(i in 0 until v.childCount) q.add(v.getChildAt(i))
            }
        }
        fun await(why:String,condition:(DrawnPrisma)->Boolean):DrawnPrisma {
            repeat(500) {
                proof.get()?.let { if(condition(it)) return it }
                SystemClock.sleep(50)
            }
            error("No rendered Prisma witness: $why; ${proof.get()}")
        }
        fun sameWorld(before:DrawnPrisma,after:DrawnPrisma) {
            check(after.terrainEpoch==before.terrainEpoch && after.moss==before.moss &&
                after.earth==before.earth && after.stone==before.stone && after.lumen==before.lumen &&
                after.miningProgress==0f) { "Fenced aim mutated world: $before -> $after" }
        }
        val initial=await("natural launch") { it.tick>20 && it.grounded }
        check(initial.moss==0 && initial.earth==0 && initial.lumen==0)
        // LUMEN presents a Short terrain ID and Byte light per viewport slot.
        // Canvas bitmap chunk counts no longer witness the gameplay path.
        check(initial.terrainSlots in 1..16384 && initial.terrainAndLightBytes==3L*initial.terrainSlots)
        waitForStableDock(); capture("prisma-surface.png")
        val reed=target("Cut wick reed")
        val panel=Rect().also { reed.getBoundsInScreen(it) }
        check(reed.className?.toString()=="android.widget.Button" && reed.isEnabled &&
            reed.isClickable && !panel.isEmpty && fieldRect().contains(panel))
        touch("Pause"); target("Expedition paused")
        check(!reed.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "A paused world accepted a stale harvest" }
        dismissDialog("Expedition paused","Pause")
        val resumedReed=target("Cut wick reed")
        check(resumedReed.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        val spent=target("Reed cut")
        check(!spent.isClickable && !resumedReed.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        checkpoint("prisma-road-virtual-button-pause-fence-harvest-and-stale-refusal")
        val rect=fieldRect()
        val tray=descriptiveView("Vesperwake inventory hotbar")
        val loc=IntArray(2); runOnMainSync { tray.getLocationOnScreen(loc) }
        val y=loc[1]-28f
        val aimX=rect.left+rect.width()*.84f
        val moveX=rect.left+rect.width()*.16f
        var radius=0f
        runOnMainSync { radius=minOf(53*firstField.resources.displayMetrics.density,
            firstField.width*.14f,(loc[1]-rect.top)*.17f) }
        check(radius>10 && y>rect.top+rect.height()*.60f)
        TouchSession { uiAutomation.injectInputEvent(it,true) }.use { touch ->
            touch.down(5,aimX,y)
            val neutral=await("neutral aim contact") { it.tick>=initial.tick+12 }
            check(neutral.moss==0 && neutral.earth==0 && neutral.lumen==0)
            requireRendered("touch alone has no action") { it[7]==0.0 && it[8]==0.0 }
            val earth=descriptiveView("Earth,")
            runOnMainSync { check(earth.performClick()) }
            touch.move(5 to (aimX to y+radius))
            requireRendered("deflected build mode never automatically spends") { it[7]==1.0 && it[8]==0.0 }
            val beforeMine=await("world before second-pointer Mine selection") { it.tick>neutral.tick }
            val mine=descriptiveView("Mossbound pick,")
            val mineBounds=Rect()
            runOnMainSync { check(mine.getGlobalVisibleRect(mineBounds)) }
            touch.down(17,mineBounds.exactCenterX(),mineBounds.exactCenterY()); touch.up(17)
            requireRendered("selecting Mine under held aim stays fenced") { it[7]==1.0 && it[8]==0.0 }
            val mineTransition=await("actual Mine mode observed after second pointer") {
                it.tick>beforeMine.tick && it.mineMode && !it.contextual
            }
            val fenced=await("actual world unchanged for twenty-four post-transition ticks") { it.tick>=mineTransition.tick+24 }
            sameWorld(beforeMine,fenced)
            touch.move(5 to (aimX to y))
            requireRendered("neutral rearms automatic Mine") { it[7]==0.0 && it[8]==0.0 }
            touch.move(5 to (aimX to y+radius))
            requireRendered("default deflection automatically mines") { it[7]==1.0 && it[8]==1.0 }
            await("deliberate re-aim changes actual terrain") { it.moss>=1 && it.terrainEpoch>fenced.terrainEpoch }
            touch.move(5 to (aimX to y)); touch.up(5)
        }
        checkpoint("prisma-second-pointer-mine-fence-authoritative-world")
        touch("Craft"); dialogAction("Rest at trail camp")
        val campUse=button("Use")
        val beforeCamp=await("camp interaction armed") { it.grounded && it.contextual }
        TouchSession { uiAutomation.injectInputEvent(it,true) }.use { touch ->
            touch.down(5,aimX,y); touch.move(5 to (aimX to y+radius))
            requireRendered("camp aim is not automatic mining") { it[7]==1.0 && it[8]==0.0 }
            touch.down(17,campUse.x,campUse.y); touch.up(17)
            requireRendered("ending camp with held aim stays fenced") { it[7]==1.0 && it[8]==0.0 }
            val campTransition=await("actual camp completion observed") {
                it.tick>beforeCamp.tick && it.mineMode && !it.contextual
            }
            val afterCamp=await("camp ended without mining for twenty-four post-transition ticks") { it.tick>=campTransition.tick+24 }
            sameWorld(beforeCamp,afterCamp)
            touch.move(5 to (aimX to y))
            requireRendered("neutral after camp rearms Mine") { it[7]==0.0 && it[8]==0.0 }
            touch.move(5 to (aimX to y+radius))
            requireRendered("deliberate re-aim after camp authorizes Mine") { it[7]==1.0 && it[8]==1.0 }
            await("real earned lumen and soil") { it.moss>=1 && it.earth>=4 && it.lumen>=1 }
            touch.up(5)
        }
        checkpoint("prisma-camp-end-fence-authoritative-world")
        requireRendered("release stops automatic action") { it[7]==0.0 && it[8]==0.0 }
        val mined=await("mining stopped") { it.grounded && it.lumen>=1 }
        val stationary=await("no action for twelve ticks") { it.tick>=mined.tick+12 }
        check(stationary.moss==mined.moss && stationary.earth==mined.earth && stationary.lumen==mined.lumen)
        capture("prisma-cave.png"); checkpoint("prisma-real-mining-cadence-neutral-and-release")
        repeat(2) {
            touch("Craft"); dialogAction("Press stone:")
            await("real pressed stone") { state -> state.stone>=it+1 }
        }
        touch("Craft"); dialogAction("Kindle lumen:")
        val crafted=await("real kindled lumen") { it.lumen>=2 && it.stone>=1 && it.moss<mined.moss }
        val lumenCell=descriptiveView("Lumen,")
        runOnMainSync { check(lumenCell.performClick()) }
        val use=button("Use")
        TouchSession { uiAutomation.injectInputEvent(it,true) }.use { touch ->
            touch.down(5,aimX,y); touch.move(5 to (aimX to y-radius))
            requireRendered("build mode aims without automatic spending") { it[7]==1.0 && it[8]==0.0 }
            val safe=await("build aim held twelve ticks") { it.tick>=crafted.tick+12 }
            check(safe.lumen==crafted.lumen)
            touch.down(17,use.x,use.y); touch.up(17)
            await("deliberate real lamp placement") { it.lumen==crafted.lumen-1 }
            touch.up(5)
        }
        capture("prisma-lamp.png"); checkpoint("prisma-real-crafting-and-deliberate-build")
        val pick=descriptiveView("Mossbound pick,")
        runOnMainSync { check(pick.performClick()) }
        val beforeJump=await("grounded before diagonal gesture") { it.grounded }
        TouchSession { uiAutomation.injectInputEvent(it,true) }.use { touch ->
            touch.down(3,moveX,y); touch.down(5,aimX,y)
            touch.move(3 to (moveX+radius*.72f to y-radius*.90f),5 to (aimX+radius to y))
            requireRendered("independent simultaneous movement and aim") { it[6]>0.0 && it[7]==1.0 && it[8]==1.0 }
            await("actual diagonal movement and upward jump") { it.y<beforeJump.y-.15 && it.x>beforeJump.x+.01 }
            capture("prisma-two-thumb.png")
            touch.up(3)
            requireRendered("aim survives independent left release") { it[6]==0.0 && it[7]==1.0 && it[8]==1.0 }
            touch.up(5)
        }
        requireRendered("both releases cancel") { it[6]==0.0 && it[7]==0.0 && it[8]==0.0 }
        checkpoint("prisma-actual-two-thumb-jump-and-independent-release")
        touch("Pause"); dialogAction("Audio"); target("Game sound enabled")
        val master=descriptiveAudioSlider("Audio Master")
        val args=Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,37f) }
        check(master.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,args))
        dialogAction("Apply")
        val preferences=targetContext.getSharedPreferences("vesper_audio",Context.MODE_PRIVATE)
        repeat(25) { if(preferences.getInt("master",-1)==37) return@repeat; SystemClock.sleep(50) }
        check(preferences.getInt("master",-1)==37 && preferences.getBoolean("cues_enabled",false))
        touch("Pause"); dialogAction("Audio"); target("Master: 37%")
        dismissDialog("Audio","Craft")
        runOnMainSync {
            val member=MainActivity::class.java.getDeclaredField("glass").apply { isAccessible=true }
            val audio=member.get(checkNotNull(resumed)) as GlassSound
            val settings=audio.readSettings()
            audio.onPrivateOutputRemoved(); audio.pause(); audio.resume()
            check(audio.diagnostics().contains("route blocked: true"))
            audio.updateSettings(settings.copy(enabled=false)); audio.updateSettings(settings)
            check(audio.diagnostics().contains("route blocked: true"))
            audio.resumeAudio(); check(audio.diagnostics().contains("route blocked: false"))
            audio.pause(); audio.onPrivateOutputRemoved(); audio.resume()
            check(audio.diagnostics().contains("route blocked: true"))
            audio.resumeAudio(); check(audio.diagnostics().contains("route blocked: false"))
        }
        checkpoint("prisma-native-audio-latch-hook-not-physical-disconnect")
        verifyPrismaAdmittedPlayback(descriptiveView("Vesperwake world"))
        val completed=await("settled completed expedition") { it.grounded }
        File(targetContext.filesDir,"prisma-runtime.txt").writeText("seed=8\nstart=$initial\nmined=$mined\ncrafted=$crafted\ncompleted=$completed\n")
        for((name,command) in listOf(
            "prisma-live-frame-stats.txt" to "dumpsys gfxinfo ${targetContext.packageName} framestats",
            "prisma-live-memory.txt" to "dumpsys meminfo ${targetContext.packageName}",
            "prisma-live-audio-flinger.txt" to "dumpsys media.audio_flinger")) {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(command)).use { input ->
                File(targetContext.filesDir,name).outputStream().use { output -> input.copyTo(output) }
            }
        }
        runOnMainSync { checkNotNull(resumed).moveTaskToBack(true) }
        val saved=awaitSlot(file.name,"Prisma pause save") { it.clockTicks>=completed.tick }.world
        check(saved.seed==8L)
        verifyPrismaRenderBudget()
        launch(); button("Pause")
        val reopenedField=descriptiveView("Vesperwake world")
        proof.set(null); runOnMainSync { reopenedField.setTag(R.id.vesper_prisma_proof,proof) }
        val reopened=await("save reopen with original position and inventory") { it.tick>saved.clockTicks && it.grounded }
        check(reopened.x==saved.x && reopened.y==saved.y && reopened.lumen==saved.count(com.shamelessabyss.vesperwake.core.Tile.LUMEN))
        capture("prisma-reopen.png"); checkpoint("prisma-settings-and-authoritative-save-reopen")
    }
    /** Real attached View callbacks; no physical focus, fold or device delivery is implied. */
    private fun verifyPrismaTouchRoomCallbacks(field:View,profile:com.shamelessabyss.vesperwake.core.ControlProfile) {
        val owner=field.javaClass
        val dock=owner.getDeclaredField("dockTop").apply { isAccessible=true }
        val original=dock.getInt(field)
        val update=owner.getDeclaredMethod("updateDock",Int::class.javaPrimitiveType).apply { isAccessible=true }
        val apply=owner.getDeclaredMethod("applyProfile",profile.javaClass).apply { isAccessible=true }
        val boundary=kotlin.math.ceil(144.0*field.resources.displayMetrics.density).toInt()
        fun checkLimited() {
            val description=field.contentDescription.toString()
            check(description.contains("Not enough room for thumb controls") && description.contains("keyboard or controller"))
            check(description.contains("press Jump to jump") && description.contains("hold Use to mine"))
        }
        try {
            update.invoke(field,boundary-1)
            apply.invoke(field,profile.copy(autoMine=false,stickJump=false))
            checkLimited()
            field.onWindowFocusChanged(false); checkLimited()
            field.onWindowFocusChanged(true); checkLimited()
            update.invoke(field,boundary)
            apply.invoke(field,profile.copy(autoMine=false,stickJump=false))
            check(!field.contentDescription.toString().contains("Not enough room"))
            check(field.contentDescription.toString().contains("press Jump to jump"))
        } finally {
            update.invoke(field,original)
            apply.invoke(field,profile)
        }
        checkpoint("prisma-attached-low-dock-profile-and-focus-callbacks")
    }
    /** Observe the active mixer's response to the real Field callback, without creating a player. */
    private fun verifyPrismaAdmittedPlayback(field:View) = evidenceClock { clock ->
        val owner=field.javaClass
        val menu=owner.getDeclaredMethod("setMenuOpen",Boolean::class.javaPrimitiveType).apply { isAccessible=true }
        val environment=owner.getDeclaredField("lastEnvironment").apply { isAccessible=true }
        val callback=owner.getDeclaredField("score").apply { isAccessible=true }
        @Suppress("UNCHECKED_CAST")
        val publish=callback.get(field) as (Double,com.shamelessabyss.vesperwake.core.Weather,Boolean,
            com.shamelessabyss.vesperwake.core.Biome,com.shamelessabyss.vesperwake.core.Moonwake)->Unit
        val activity=checkNotNull(resumed as? MainActivity)
        fun audioOwner():String {
            var report=""
            runOnMainSync { report=activity.buildEidolithDiagnosticsJson() }
            val diagnostics=org.json.JSONObject(report)
            val name=diagnostics.getString("audio_owner")
            check(name in setOf("RESONANCE_AAUDIO","GLASSSOUND_FALLBACK"))
            check(diagnostics.getJSONObject("renderer_backend").optBoolean("aaudio_active")==
                (name=="RESONANCE_AAUDIO")) { "Inconsistent mixer ownership: $name" }
            return name
        }
        val mixer=audioOwner()
        val lines=StringBuilder("Injected admitted-cue callback wiring. Owner=$mixer. Physical audibility unmeasured.\n")
        // Pause simulation publications only. The Activity remains resumed and audio stays live.
        runOnMainSync { menu.invoke(field,true) }
        try {
            val deadline=SystemClock.uptimeMillis()+5000
            while(clock.get()?.paused!=true && SystemClock.uptimeMillis()<deadline) SystemClock.sleep(20)
            check(clock.get()?.paused==true) { "Simulation did not acknowledge the score gate" }
            val fallback=if(mixer=="GLASSSOUND_FALLBACK") {
                val member=MainActivity::class.java.getDeclaredField("glass").apply { isAccessible=true }
                member.get(activity) as GlassSound
            } else null
            for((cue,key) in listOf(
                com.shamelessabyss.vesperwake.core.Moonwake.FIRST_COLOR to "moonwake-FIRST_COLOR",
                com.shamelessabyss.vesperwake.core.Moonwake.UNDER_STONE to "moonwake-UNDER_STONE",
                com.shamelessabyss.vesperwake.core.Moonwake.RAIN to "music-RAIN")) {
                val cave=cue==com.shamelessabyss.vesperwake.core.Moonwake.UNDER_STONE
                val track=if(cave) 3 else 1
                val gain=(cue.gain*100f).toInt()
                runOnMainSync { publish(.05,com.shamelessabyss.vesperwake.core.Weather.RAIN,cave,
                    com.shamelessabyss.vesperwake.core.Biome.LANTERNFEN,cue) }
                var observed=""
                var matchedFrames:Long?=null
                var playing=false
                for(attempt in 0 until 160) {
                    if(fallback!=null) {
                        runOnMainSync { observed=fallback.diagnostics() }
                        playing=observed.contains("Music: target=$key; current=$key; playing=true; pending=false")
                    } else {
                        var raw=""
                        runOnMainSync { raw=activity.exportNativeSentinelJson() }
                        val report=org.json.JSONObject(raw)
                        val actual=report.getInt("music_track")
                        val target=report.getInt("music_gain_pct")
                        val frames=report.getLong("music_frames")
                        observed="track=$actual gain=$target expected=$track/$gain frames=$matchedFrames->$frames"
                        // A queued target or live stream alone cannot demonstrate cue playback.
                        // Demand two matching consumed blocks with new music frames between them.
                        if(actual==track && target==gain) {
                            playing=matchedFrames?.let { frames>it } ?: false
                            matchedFrames=frames
                        } else matchedFrames=null
                    }
                    if(playing) break
                    SystemClock.sleep(50)
                }
                check(audioOwner()==mixer) { "Mixer ownership changed during $cue" }
                check(playing) { "Admitted $cue did not reach actual player: $observed" }
                lines.append("$cue\n$observed\n")
            }
        } finally {
            runOnMainSync {
                environment.set(field,null) // Next real worker snapshot restores its own admitted cue.
                menu.invoke(field,false)
            }
        }
        File(targetContext.filesDir,"prisma-admitted-audio.txt").writeText(lines.toString())
        checkpoint("prisma-admitted-cue-reaches-native-player-not-audibility")
    }
    private fun verifyPrismaRenderBudget() {
        val cols=96; val rows=80
        val cells=IntArray(cols*rows) { com.shamelessabyss.vesperwake.core.Tile.STONE.ordinal }
        val timings=LongArray(120); val heaps=LongArray(120)
        var atlas:SpriteAtlas?=null; var painter:TerrainSpritePainter?=null; var bitmap:Bitmap?=null
        var canvas:android.graphics.Canvas?=null
        var maxBuilds=0; var maxBytes=0L; var maxDirect=0
        runOnMainSync {
            atlas=SpriteAtlas(targetContext.assets); painter=TerrainSpritePainter(checkNotNull(atlas))
            bitmap=Bitmap.createBitmap(960,800,Bitmap.Config.ARGB_8888)
            canvas=android.graphics.Canvas(checkNotNull(bitmap))
        }
        try {
            for(frame in timings.indices) {
                runOnMainSync {
                    val renderer=checkNotNull(painter)
                    val started=System.nanoTime()
                    renderer.draw(checkNotNull(canvas),cells,cols,rows,if(frame<30) 0 else frame-30,80,0f,0f,10f)
                    timings[frame]=System.nanoTime()-started
                    heaps[frame]=android.os.Debug.getNativeHeapAllocatedSize()
                    check(renderer.bitmapBuilds<=2 && renderer.cachedBytes<=4L*1024*1024 && renderer.cachedChunks<=24)
                    check(renderer.directTileDraws>0) { "All-solid overflow must use direct atlas draws" }
                    maxBuilds=maxOf(maxBuilds,renderer.bitmapBuilds)
                    maxBytes=maxOf(maxBytes,renderer.cachedBytes)
                    maxDirect=maxOf(maxDirect,renderer.directTileDraws)
                }
                SystemClock.sleep(5)
            }
            val result=org.json.JSONObject().put("method","Android offscreen software Canvas; 960x800 all-solid viewport, 96x80 tiles; 30 warm-up + 90 integer-column pan redraws. CPU submission wall time, NOT HWUI/GPU/presentation FPS.")
                .put("layout",geometry).put("max_bitmap_builds_per_redraw",maxBuilds)
                .put("max_tracked_resident_bytes",maxBytes).put("max_direct_tile_draws",maxDirect)
                .put("redraw_ns",org.json.JSONArray(timings.toList())).put("process_native_heap_bytes",org.json.JSONArray(heaps.toList()))
            File(targetContext.filesDir,"prisma-render-stress.json").writeText(result.toString(2)+"\n")
            checkpoint("prisma-android-offscreen-wide-pan-allocation-budget")
        } finally {
            runOnMainSync { painter?.close(); atlas?.close(); bitmap?.recycle() }
        }
    }
    private fun descriptiveAudioSlider(label:String):AccessibilityNodeInfo {
        repeat(30) {
            val q=ArrayDeque<AccessibilityNodeInfo>()
            uiAutomation.rootInActiveWindow?.let { q.add(it) }
            while(q.isNotEmpty()) {
                val n=q.removeFirst()
                if(n.isVisibleToUser && n.contentDescription?.toString()==label) return n
                for(i in 0 until n.childCount.coerceAtMost(48)) n.getChild(i)?.let { q.add(it) }
            }
            SystemClock.sleep(100)
        }
        error("No accessible audio slider: $label")
    }
    private fun seedBellFixture() {
        val world=Sandbox.begin(8L)
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.THREE
        val file=File(targetContext.filesDir,slot.basename)
        check(!prefs.contains("active") && !file.exists()) { "Bell scenario requires fresh disposable app data" }
        val air=com.shamelessabyss.vesperwake.core.Tile.LUMEN
        val ground=com.shamelessabyss.vesperwake.core.Tile.EARTH
        val moss=com.shamelessabyss.vesperwake.core.Tile.MOSS
        val stone=com.shamelessabyss.vesperwake.core.Tile.STONE
        fun extract(x:Int,y:Int,t:com.shamelessabyss.vesperwake.core.Tile,dx:Double,dy:Double) {
            val target=com.shamelessabyss.vesperwake.core.ToolRay.Cell(x,y)
            val count=world.requiredMiningTicks(t)
            check(world.tile(x,y)==t && count>0)
            repeat(count) { i ->
                check(com.shamelessabyss.vesperwake.core.ToolRay.trace(world.x,world.y,dx,dy,1.0,world::tile).mine==target)
                val got=world.workMine(x,y)
                val expected=if(i+1==count) com.shamelessabyss.vesperwake.core.MineResult.MINED else com.shamelessabyss.vesperwake.core.MineResult.WORKING
                check(got==expected); world.tick()
            }
            repeat(20){world.tick()}
        }
        repeat(20){world.tick()}
        extract(0,10,moss,0.0,1.0)
        for(y in 11..14) extract(0,y,ground,0.0,1.0)
        repeat(2){check(world.craft(com.shamelessabyss.vesperwake.core.Recipe.PRESS_STONE))}
        check(world.craftMossboundPick())
        extract(0,15,air,0.0,1.0)
        extract(1,15,stone,1.0,0.0); extract(2,15,stone,1.0,0.0)
        check(world.place(2,15,air) && world.count(air)==0 && world.count(stone)==2)
        java.nio.channels.FileChannel.open(file.toPath(),java.nio.file.StandardOpenOption.CREATE_NEW,
            java.nio.file.StandardOpenOption.WRITE).use { channel ->
            val bytes=java.nio.ByteBuffer.wrap(world.encode())
            while(bytes.hasRemaining()) check(channel.write(bytes)>0)
            channel.force(true)
        }
        check(decoded(slot.basename)?.world?.seed==8L && prefs.edit().putString("active",slot.name).commit())
        checkpoint("bell-fixture-earned-lamp-on-real-terrain")
    }
    private fun pointTap(point:PointF) {
        val now=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
            val event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,point.x,point.y,0)
            event.source=InputDevice.SOURCE_TOUCHSCREEN
            try { check(uiAutomation.injectInputEvent(event,true)) { "Guard tap could not be dispatched" } }
            finally { event.recycle() }
        }
    }
    private fun seedWispWorld():com.shamelessabyss.vesperwake.core.WorldSlot {
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.TWO
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        val folder=targetContext.filesDir
        check(BuildConfig.DEBUG && !prefs.contains("active") && checkNotNull(folder.list()).none { file ->
            com.shamelessabyss.vesperwake.core.WorldSlot.entries.any { file.startsWith(it.basename) }
        }) { "Wisp scenario requires fresh disposable test data" }
        val world=Sandbox.begin(8L)
        val ray=com.shamelessabyss.vesperwake.core.ToolRay
        fun extract(y:Int,tile:com.shamelessabyss.vesperwake.core.Tile) {
            val cell=com.shamelessabyss.vesperwake.core.ToolRay.Cell(0,y)
            val duration=world.requiredMiningTicks(tile)
            check(duration>0 && world.tile(0,y)==tile)
            repeat(duration) { tick ->
                check(ray.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine==cell)
                val last=if(tick==duration-1) com.shamelessabyss.vesperwake.core.MineResult.MINED
                    else com.shamelessabyss.vesperwake.core.MineResult.WORKING
                check(world.workMine(0,y)==last)
                world.tick()
            }
            repeat(20) { world.tick() }
        }
        repeat(20) { world.tick() }
        extract(10,com.shamelessabyss.vesperwake.core.Tile.MOSS)
        for(y in 11..14) extract(y,com.shamelessabyss.vesperwake.core.Tile.EARTH)
        repeat(2) { check(world.craft(com.shamelessabyss.vesperwake.core.Recipe.PRESS_STONE)) }
        check(world.craftMossboundPick())
        extract(15,com.shamelessabyss.vesperwake.core.Tile.LUMEN)
        check(world.count(com.shamelessabyss.vesperwake.core.Tile.LUMEN)==1)
        val bytes=world.encode()
        val clone=Sandbox.decode(bytes)
        val wisp=com.shamelessabyss.vesperwake.core.LumenWisps()
        check(wisp.launch(clone,0.0,-1.0))
        repeat(32) { clone.tick(); wisp.step(clone) }
        check(wisp.list().single().settled && wisp.emitters().size==1)
        val file=File(folder,slot.basename)
        java.nio.channels.FileChannel.open(file.toPath(),java.nio.file.StandardOpenOption.CREATE_NEW,
            java.nio.file.StandardOpenOption.WRITE).use { channel ->
            val body=java.nio.ByteBuffer.wrap(bytes)
            while(body.hasRemaining()) check(channel.write(body)>0)
            channel.force(true)
        }
        check(prefs.edit().putString("active",slot.name).commit())
        return slot
    }

    private fun clickNativeAction(label:String, byDescription:Boolean) {
        repeat(60) {
            val root=uiAutomation.rootInActiveWindow
            val nodes=ArrayDeque<AccessibilityNodeInfo>()
            if(root?.packageName?.toString()==targetContext.packageName) nodes.add(root)
            var visited=0
            while(nodes.isNotEmpty() && visited++<512) {
                val node=nodes.removeFirst()
                val name=if(byDescription) node.contentDescription else node.text
                if(node.packageName?.toString()==targetContext.packageName &&
                    node.className?.toString()==Button::class.java.name &&
                    node.isVisibleToUser && node.isEnabled && node.isClickable &&
                    name?.toString()==label) {
                    check(node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        "Native $label rejected an accessibility click"
                    }
                    return
                }
                for(i in 0 until node.childCount.coerceAtMost(64)) node.getChild(i)?.let { nodes.add(it) }
            }
            SystemClock.sleep(100L)
        }
        error("No visible enabled native button with exact accessibility label: $label")
    }

    private fun openNativeFieldDiagnostics() {
        clickNativeAction("Pause",byDescription=true)
        target("Expedition paused")
        clickNativeAction("Field diagnostics",byDescription=false)
        target("Field diagnostics")
    }

    private fun verifyWispRuntime() {
        val slot=seedWispWorld()
        val sample=java.util.concurrent.atomic.AtomicReference<DrawnWispFrame>()
        val clock=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        WispFrameProbe.attach(sample); MenuClockProbe.attach(clock)
        try {
            launchFieldFixture(); button("Jump"); waitForStableDock()
            val control=descriptiveView("Earth, 0 available")
            var px=0f; var py=0f
            runOnMainSync {
                val xy=IntArray(2); control.getLocationOnScreen(xy)
                px=xy[0]+control.width/2f; py=xy[1]+control.height/2f
            }
            pointTap(PointF(px,py)); descriptiveView("Earth, 0 available, selected")
            fun frame(why:String,passes:(DrawnWispFrame)->Boolean):DrawnWispFrame {
                repeat(88) {
                    sample.get()?.let { if(passes(it)) return it }
                    SystemClock.sleep(45L)
                }
                error("Missing drawn Wisp witness $why: ${sample.get()}")
            }
            fun arm() {
                waitForStableDock()
                touch("Craft"); target("Fieldwork")
                // Below the first three wrapping recipe rows on compact screens.
                scrollDialogTo("Lumen Wisp:"); dialogAction("Lumen Wisp:")
                button("Use")
                frame("free explicit arming") { it.armed && it.carried==1 && it.live==0 }
                val surface=descriptiveView("Vesperwake world")
                runOnMainSync {
                    val node=surface.createAccessibilityNodeInfo()
                    check(node.contentDescription?.toString()?.contains("Wisp armed · Aim and press Use")==true)
                }
            }
            arm()
            // Use without Aim is not a cast; next native modal revokes the pending lease.
            clickNativeAction("Use",byDescription=true); frame("unaimed Use did not charge") { it.armed && it.carried==1 && it.live==0 }
            openNativeFieldDiagnostics()
            frame("modal cancelled still-unspent arming") { !it.armed && it.carried==1 && it.live==0 }
            dismissDialog("Field diagnostics","Jump")
            arm()
            val rect=fieldRect()
            val tray=descriptiveView("Vesperwake inventory hotbar")
            val y0=IntArray(2); runOnMainSync { tray.getLocationOnScreen(y0) }
            val x=rect.left+rect.width()*.78f
            val y=minOf(rect.top+rect.height()*.83f,y0[1]-24f)
            check(y>=rect.top+rect.height()*.63f)
            val armed=checkNotNull(sample.get())
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { fingers ->
                fingers.down(5,x,y)
                fingers.move(5 to (x to y-rect.height()*.15f))
                witnessThumb(false,true,AtomicBoolean(false))
                frame("Aim alone left Lumen available") { it.tick>armed.tick && it.armed && it.carried==1 && it.live==0 }
                clickNativeAction("Guard",byDescription=true)
                val guardAt=checkNotNull(sample.get()).tick
                frame("Guard is not a Wisp cast") { it.tick>guardAt && it.armed && it.carried==1 && it.live==0 }
                clickNativeAction("Use",byDescription=true)
                frame("one cast produced a rendered air glyph and charged precisely 1") {
                    !it.armed && it.carried==0 && it.live==1 && it.drawn==1
                }
                fingers.up(5)
            }
            frame("settled Wisp contributed actual cave light") {it.carried==0 && it.live==1 && it.settledLit==1}
            capture("genesis-wisp-settled.png")
            openNativeFieldDiagnostics()
            val until=SystemClock.uptimeMillis()+2_000L
            while(clock.get()?.paused!=true && SystemClock.uptimeMillis()<until) SystemClock.sleep(45L)
            val hold=checkNotNull(clock.get())
            check(hold.paused)
            val paused=frame("settled Wisp retained and stopped under the modal") {
                it.tick==hold.tick && it.carried==0 && it.live==1 && it.settledLit==1
            }
            repeat(4) {
                SystemClock.sleep(75L)
                check(clock.get()?.tick==hold.tick && sample.get()?.tick==paused.tick)
            }
            dismissDialog("Field diagnostics","Jump")
            descriptiveView("Earth, 0 available, selected")
            parkAndFenceSlotWorld()
            awaitSlot(slot.basename,"saved one-Lumen Wisp charge") { it.count(com.shamelessabyss.vesperwake.core.Tile.LUMEN)==0 }
            sample.set(null)
            launchFieldFixture(); button("Jump")
            frame("reopening spent Lumen did not restore transient Wisps") {it.carried==0 && it.live==0}
            checkpoint("native-wisp-guard-aim-and-menu-free-single-use-charged-and-saved-without-persisting-wisp")
        } finally {
            MenuClockProbe.detach(clock); WispFrameProbe.detach(sample)
        }
    }

    private fun verifyBellRuntime() {
        seedBellFixture()
        launch(); button("Jump")
        val field=descriptiveView("Vesperwake world")
        val d=java.util.concurrent.atomic.AtomicReference<DrawnBell>()
        runOnMainSync { field.setTag(R.id.vesper_bell_proof,d) }
        try {
            waitForStableDock()
            touch("Craft"); target("Fieldwork"); dialogAction("The Bell Below:")
            val guard=button("Guard"); val use=button("Use")
            waitForStableDock()
            val rect=fieldRect()
            val tray=descriptiveView("Vesperwake inventory hotbar")
            val loc=IntArray(2); runOnMainSync { tray.getLocationOnScreen(loc) }
            val aimX=rect.left+rect.width()*.78f
            val aimY=loc[1]-24f
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { touch ->
                touch.down(5,aimX,aimY)
                touch.move(5 to (aimX+rect.width()*.16f to aimY))
                witnessThumb(false,true,AtomicBoolean(false))
                touch.down(17,use.x,use.y); touch.up(17); touch.up(5)
            }
            val pressed=mutableSetOf<Int>();val reflected=mutableSetOf<Int>()
            val stop=SystemClock.uptimeMillis()+16_000
            val forbidden=setOf(com.shamelessabyss.vesperwake.core.BellState.BLOCKED,
                com.shamelessabyss.vesperwake.core.BellState.DODGED,com.shamelessabyss.vesperwake.core.BellState.HIT,
                com.shamelessabyss.vesperwake.core.BellState.DORMANT,com.shamelessabyss.vesperwake.core.BellState.RETREATED)
            while(SystemClock.uptimeMillis()<stop) {
                val drawn=d.get()
                if(drawn!=null) {
                    val trial=drawn.trial
                    check(trial.site==com.shamelessabyss.vesperwake.core.BellSite(1,15,2) && trial.focus==3 &&
                        trial.state !in forbidden) { "Unexpected actual Bell state: $drawn" }
                    when(trial.state) {
                        com.shamelessabyss.vesperwake.core.BellState.TELLS ->
                            if(trial.guardWindow && trial.remaining>=3 && pressed.add(trial.resonance)) {
                                pointTap(guard)
                                checkpoint("bell-native-guard-${trial.resonance}-remaining-${trial.remaining}-drawtick-${drawn.tick}")
                            }
                        com.shamelessabyss.vesperwake.core.BellState.STAGGERED -> reflected.add(trial.resonance)
                        com.shamelessabyss.vesperwake.core.BellState.QUIET -> {
                            check(trial.resonance==0 && pressed==setOf(3,2,1) && reflected==setOf(2,1))
                            capture("genesis-bell-quiet.png")
                            checkpoint("bell-quiet-all-three-touches-no-focus-loss")
                            return
                        }
                        else -> Unit
                    }
                }
                SystemClock.sleep(4)
            }
            error("No rendered Bell victory; drawn=${d.get()}, pressed=$pressed, reflected=$reflected")
        } finally { runOnMainSync { field.setTag(R.id.vesper_bell_proof,null) } }
    }
    private fun verifyModalClock() {
        val proof=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        MenuClockProbe.attach(proof)
        try {
            launch(); button("Info")
            fun waitFor(reason:String,ok:(MenuClockObservation)->Boolean):MenuClockObservation {
                repeat(80) {
                    val observed=proof.get()
                    if(observed!=null && ok(observed)) return observed
                    SystemClock.sleep(60)
                }
                error("No worker clock witness for $reason; last=${proof.get()}")
            }
            val initial=waitFor("running clock"){!it.paused && it.tick>=6}
            touch("Info"); target("Field diagnostics")
            val frozen=waitFor("worker acknowledged Info freeze"){it.paused && it.modalRevision>initial.modalRevision}
            SystemClock.sleep(1_200)
            check(proof.get()?.tick==frozen.tick && proof.get()?.paused==true)
            dialogAction("Controls"); target("Mobile controls")
            SystemClock.sleep(1_200)
            check(proof.get()?.tick==frozen.tick && proof.get()?.modalRevision==frozen.modalRevision &&
                proof.get()?.paused==true)
            checkpoint("modal-nesting-preserved-frozen-game-tick")
            dismissDialog("Mobile controls","Info")
            val resumed=waitFor("post-menu first tick"){!it.paused && it.modalRevision>frozen.modalRevision && it.firstResumeAfter>=0}
            check(resumed.firstResumeBefore==frozen.tick && resumed.firstResumeAfter==frozen.tick+1) { "Menu replayed a tick backlog: $resumed" }
            waitFor("several normal ticks after reopening"){it.tick>=frozen.tick+3 && !it.paused}
            requireRendered("LUMEN Vulkan uses a post-menu clock snapshot"){it[4]>frozen.tick}
            checkpoint("modal-dismissal-resumed-one-normal-tick-without-catchup")
        } finally { MenuClockProbe.detach(proof) }
    }
    private fun verifyClipboardDiagnostics() {
        launch(); button("Jump"); waitForStableDock()
        touch("Info"); target("Field diagnostics"); target("LUMEN Direct Vulkan")
        dialogAction("Copy diagnostics")
        target("Diagnostics copied")
        var report:String?=null
        runOnMainSync {
            val manager=targetContext.getSystemService(android.content.ClipboardManager::class.java)
            report=manager?.primaryClip?.getItemAt(0)?.text?.toString()
        }
        val copied=checkNotNull(report) { "App-owned focused diagnostics did not reach the clipboard" }
        check(listOf("EIDOLITH backend:","LUMEN Direct Vulkan","epoch=","gen=","genFrames=","Active play ·","Repeat Vulkan counter","Frame callback intervals","App redraw intervals","App world draw wall time","Sound:","No telemetry is sent.").all { copied.contains(it) })
        checkpoint("local-clipboard-diagnostics-validated")
    }
    private fun verifyFieldPack(evidence:java.util.concurrent.atomic.AtomicReference<MenuClockObservation>?=null) {
        launchFieldFixture(); waitForStableDock()
        runOnMainSync { verifyFieldworkAccessibilityForSmoke(checkNotNull(resumed)) }
        checkpoint("fieldwork-compat-accessibility-roles")
        touch("Craft"); target("Fieldwork"); dialogAction("Field Pack")
        target("Survey stock"); target("No materials carried"); target("Tool roll")
        dialogAction("Workshop")
        target("Workshop"); target("Earth 0/2"); target("Missing 2 Earth")
        check(!target("Craft Press Stone").isEnabled) { "Crafting accepted materials the player does not have" }
        if(evidence==null) capture("genesis-field-workshop.png")
        else capturePausedModal("genesis-empty-workshop-qualified.png",evidence,
            "Workshop","Missing 2 Earth","Craft Press Stone")
        dismissDialog("Workshop","Jump")
        waitForStableDock()
        val earth=descriptiveView("Earth, 0 available")
        val first=earth.contentDescription.toString()
        val spot=IntArray(2)
        runOnMainSync {
            earth.getLocationOnScreen(spot)
            spot[0]+=earth.width/2; spot[1]+=earth.height/2
        }
        val now=SystemClock.uptimeMillis()
        fun send(action:Int):Boolean {
            val motion=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,spot[0].toFloat(),spot[1].toFloat(),0)
            motion.source=InputDevice.SOURCE_TOUCHSCREEN
            try { return uiAutomation.injectInputEvent(motion,true) } finally { motion.recycle() }
        }
        check(send(MotionEvent.ACTION_DOWN))
        try {
            SystemClock.sleep(740)
            target("Survey stock")
        } finally {
            send(MotionEvent.ACTION_UP)
        }
        check(earth.contentDescription.toString()==first && !earth.isSelected) { "Long press changed hotbar selection" }
        if(evidence==null) capture("genesis-field-pack.png")
        else capturePausedModal("genesis-field-pack-qualified.png",evidence,
            "Field Pack","Survey stock","Tool roll","Equip from pack")
        dismissDialog("Field Pack","Jump")
        checkpoint("field-pack-long-touch-and-workshop-validated")
    }

    private fun verifyGlassbackCover(cover:Boolean) {
        fun prop(key:String)=android.os.ParcelFileDescriptor.AutoCloseInputStream(
            uiAutomation.executeShellCommand("getprop $key")).use { it.readBytes().decodeToString().trim() }
        check(BuildConfig.DEBUG && targetContext.packageName=="com.shamelessabyss.vesperwake" &&
            (prop("ro.kernel.qemu")=="1" || prop("ro.boot.qemu")=="1")) { "Fresh standard DEBUG QEMU only" }
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.TWO
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        check(!prefs.contains("active") && checkNotNull(targetContext.filesDir.list()).none { file ->
            com.shamelessabyss.vesperwake.core.WorldSlot.entries.any { file.startsWith(it.basename) }
        })
        val staged=glassbackNativeFixture()
        java.nio.file.Files.write(File(targetContext.filesDir,slot.basename).toPath(),staged.bytes,
            java.nio.file.StandardOpenOption.CREATE_NEW)
        check(prefs.edit().putString("active",slot.name).commit())
        launch(); button("Jump"); waitForStableDock()
        val surface=descriptiveView("Vesperwake world")
        // Debug-only instrumentation reflection reads the actual immutable published Frame.
        val latest=surface.javaClass.getDeclaredField("latest").apply { isAccessible=true }
        data class Combat(val tick:Long,val warning:com.shamelessabyss.vesperwake.core.StrikeWarning?,
                          val result:com.shamelessabyss.vesperwake.core.EncounterEvent,val resolve:Int)
        var fields:List<java.lang.reflect.Field> = emptyList()
        fun awaitCombat(label:String,ok:(Combat)->Boolean):Combat {
            val until=SystemClock.uptimeMillis()+17_000
            while(SystemClock.uptimeMillis()<until) {
                val frame=latest.get(surface)
                if(frame!=null) {
                    if(fields.isEmpty()) fields=listOf("clockTicks","warning","reaction","resolve").map {
                        frame.javaClass.getDeclaredField(it).apply { isAccessible=true }
                    }
                    val sample=Combat(fields[0].getLong(frame),
                        fields[1].get(frame) as com.shamelessabyss.vesperwake.core.StrikeWarning?,
                        fields[2].get(frame) as com.shamelessabyss.vesperwake.core.EncounterEvent,fields[3].getInt(frame))
                    if(ok(sample)) return sample
                }
                SystemClock.sleep(25)
            }
            error("Glassback proof did not observe $label")
        }
        val before=awaitCombat("open ground before the warning") {
            it.tick in staged.tick..(staged.tick+350) && it.resolve==3 && it.warning==null
        }
        fun warning()=awaitCombat("actual Glassback warning") {
            it.tick>before.tick && it.resolve==3 && it.warning!=null
        }.also {
            checkpoint("glassback-native-warning-${it.tick}-release-${checkNotNull(it.warning).release}")
        }
        val earth=com.shamelessabyss.vesperwake.core.Tile.EARTH
        val build=java.util.concurrent.atomic.AtomicReference<DrawnBuildPreview>()
        runOnMainSync { surface.setTag(R.id.vesper_build_target_proof,build) }
        try {
            val tell=if(cover) {
                touch("Cycle tool"); descriptiveView("Earth, 2 available, selected")
                val rect=fieldRect()
                val tray=descriptiveView("Vesperwake inventory hotbar")
                val screen=IntArray(2)
                runOnMainSync { tray.getLocationOnScreen(screen) }
                val height=screen[1]-rect.top
                check(height>0)
                val radius=minOf(53f*surface.resources.displayMetrics.density,rect.width()*.14f,height*.17f)
                val x=rect.left+rect.width()*.78f; val y=rect.top+height*.72f; val use=button("Use")
                TouchSession { uiAutomation.injectInputEvent(it,true) }.use { contacts ->
                    contacts.down(4,x,y)
                    contacts.move(4 to (x+.72f*radius to y+.54f*radius))
                    fun ready(frame:DrawnBuildPreview?)=frame?.material==earth && frame.x==staged.target.x &&
                        frame.y==staged.target.y && frame.stock==2 &&
                        frame.status==com.shamelessabyss.vesperwake.core.PlacementStatus.READY
                    val aimUntil=SystemClock.uptimeMillis()+2_500
                    while(!ready(build.get()) && SystemClock.uptimeMillis()<aimUntil) SystemClock.sleep(25)
                    check(ready(build.get())) { "No rendered exact Earth cover target: ${build.get()}" }
                    val seen=warning()
                    check(ready(build.get()) && checkNotNull(seen.warning).release-seen.tick>=12L)
                    contacts.down(9,use.x,use.y); contacts.up(9)
                    val commitUntil=SystemClock.uptimeMillis()+3_000
                    while(build.get()?.committed!=true && SystemClock.uptimeMillis()<commitUntil) SystemClock.sleep(20)
                    val placed=checkNotNull(build.get()); val placedTick=checkNotNull(placed.committedTick)
                    check(placed.committed==true && placed.stock==1 &&
                        placedTick>=seen.tick && placedTick<checkNotNull(seen.warning).release)
                    checkpoint("glassback-native-placed-before-release-tick-$placedTick")
                    contacts.up(4)
                    seen
                }
            } else warning()
            val release=checkNotNull(tell.warning).release
            val expected=if(cover) com.shamelessabyss.vesperwake.core.EncounterEvent.COVERED
                else com.shamelessabyss.vesperwake.core.EncounterEvent.HIT
            val end=awaitCombat("release $expected") {
                it.tick in release..(release+65) && it.result==expected && it.warning==null
            }
            check(end.resolve==if(cover) 3 else 2)
            checkpoint("glassback-native-result-${end.result}-tick-${end.tick}-resolve-${end.resolve}")
            if(cover) {
                touch("Info"); target("Field diagnostics"); dialogAction("Journal"); target("Where Stone Stands")
                dialogAction("Where Stone Stands"); target("Solid cover stopped an ordinary Glassback strike")
                dismissDialog("Where Stone Stands","Jump")
            }
            val old=checkNotNull(resumed)
            runOnMainSync { old.recreate() }
            val deadline=SystemClock.uptimeMillis()+8_000
            while((resumed==null || resumed===old) && SystemClock.uptimeMillis()<deadline) SystemClock.sleep(50)
            check(resumed!=null && resumed!==old)
            awaitSlot(slot.basename,"native Glassback terrain and stock readback") {
                it.count(earth)==(if(cover) 1 else 2) &&
                    it.tile(staged.target.x,staged.target.y)==(if(cover) earth else com.shamelessabyss.vesperwake.core.Tile.AIR)
            }
        } finally { runOnMainSync { surface.setTag(R.id.vesper_build_target_proof,null) } }
    }
    private fun verifyFocusedTrailmarkMenu() {
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.TWO
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        check(BuildConfig.DEBUG && !prefs.contains("active") && checkNotNull(targetContext.filesDir.list()).none { file ->
            com.shamelessabyss.vesperwake.core.WorldSlot.entries.any { file.startsWith(it.basename) }
        }) { "Trailmark smoke needs fresh disposable app data" }
        val world=Sandbox.begin(2L)
        fun surface(x:Int)=(-8..20).first { world.tile(x,it)!=com.shamelessabyss.vesperwake.core.Tile.AIR }
        check((-1..4).all{surface(it)==surface(0)})
        java.nio.file.Files.write(File(targetContext.filesDir,slot.basename).toPath(),world.encode(),
            java.nio.file.StandardOpenOption.CREATE_NEW)
        check(prefs.edit().putString("active",slot.name).commit())
        val proof=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        MenuClockProbe.attach(proof)
        try {
            launch(); button("Jump"); waitForStableDock()
            requireRendered("seed-two field settled") { it[4]>=20.0 }
            explorationViewport("begin")
            fun markHere() {
                openSurvey(); target("A Light to Come Back To")
                val tick=checkNotNull(proof.get()).tick
                dialogAction("Mark footing")
                requireRendered("worker recorded a mark after closing Survey") { it[4]>tick+2 && it[6]==0.0 }
            }
            fun moveUntil(code:Int,label:String,test:(Double)->Boolean) {
                val start=SystemClock.uptimeMillis()
                fun send(action:Int) {
                    val e=KeyEvent(start,SystemClock.uptimeMillis(),action,code,0,0,
                        KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_KEYBOARD)
                    check(uiAutomation.injectInputEvent(e,true))
                }
                send(KeyEvent.ACTION_DOWN)
                try { requireRendered(label) { test(it[5]) } }
                finally { send(KeyEvent.ACTION_UP) }
                requireRendered("movement released") { it[6]==0.0 }
            }
            markHere()
            openSurvey()
            target("You’re standing at trailmark 1.") // Exact settled center of pristine seed-two spawn.
            val weatherLabels=com.shamelessabyss.vesperwake.core.RainShelterStatus.entries
                .filter { it!=com.shamelessabyss.vesperwake.core.RainShelterStatus.NOT_READY }
            check(weatherLabels.count { find(it.text)!=null }==1) // One actual current spot reading.
            dismissDialog("A Light to Come Back To","Jump")
            moveUntil(KeyEvent.KEYCODE_D,"walked a few tiles east") { it in 3.0..3.85 }
            markHere()
            moveUntil(KeyEvent.KEYCODE_A,"walked back under the first mark") { it in .27.. .88 }
            fun nearbyFirstMarkText():String {
                val report=target("trailmark 1").text.toString()
                return listOf("You’re standing at trailmark 1.",
                    "Trailmark 1 is on this map tile. Settle on its footing.").single { report.contains(it) }
            }
            openSurvey(); val localMarkText=nearbyFirstMarkText()
            val until=SystemClock.uptimeMillis()+4_000L
            while(proof.get()?.paused!=true && SystemClock.uptimeMillis()<until) SystemClock.sleep(40)
            val held=checkNotNull(proof.get()).also { check(it.paused) }
            fun unchanged() {
                val now=checkNotNull(proof.get())
                check(now.paused && now.tick==held.tick && now.modalRevision==held.modalRevision)
            }
            dialogAction("Manage"); target("Session trailmarks")
            dialogAction("Trailmark 2:")
            target("Guidance checks flat footing only.")
            dialogAction("Follow"); target("· following")
            unchanged()
            dialogAction("Survey"); target("walking tiles right")
            check(target("Trailmark 2:").text.toString().contains("walking tiles right"))
            unchanged()
            dialogAction("Manage"); dialogAction("Use nearest mark"); target("Nearest mark · active")
            dialogAction("Survey"); check(nearbyFirstMarkText()==localMarkText)
            unchanged()
            dismissDialog("A Light to Come Back To","Jump")
            requireRendered("after closing Survey game resumed with neutral controls") {
                it[4]>held.tick+1 && it[6]==0.0 && it[7]==0.0 && it[8]==0.0
            }
            explorationViewport("end")
            checkpoint("native-focused-trailmark-held-modal-clock-and-explicit-nearest-reset")
        } finally { MenuClockProbe.detach(proof) }
    }

    private fun verifyMiningStatusA11y() {
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.TWO
        val earth=com.shamelessabyss.vesperwake.core.Tile.EARTH
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        check(BuildConfig.DEBUG && !prefs.contains("active") && ControlStore(targetContext).read()==com.shamelessabyss.vesperwake.core.ControlProfile() &&
            checkNotNull(targetContext.filesDir.list()).none { file ->
                com.shamelessabyss.vesperwake.core.WorldSlot.entries.any { file.startsWith(it.basename) }
            }) { "Mining accessibility smoke needs fresh disposable app data" }
        val fixture=cappedMiningFixture()
        val save=File(targetContext.filesDir,slot.basename)
        java.nio.file.Files.write(save.toPath(),fixture,java.nio.file.StandardOpenOption.CREATE_NEW)
        check(prefs.edit().putString("active",slot.name).commit())
        data class Spoken(val time:Long,val text:String)
        val spoken=java.util.concurrent.ConcurrentLinkedQueue<Spoken>()
        val overflow=AtomicBoolean(false)
        val events=java.util.concurrent.atomic.AtomicInteger(0)
        val description="Vesperwake world. Earth full. Place some or craft Press Stone."
        uiAutomation.setOnAccessibilityEventListener { e ->
            if(e.eventType==android.view.accessibility.AccessibilityEvent.TYPE_ANNOUNCEMENT &&
                e.packageName?.toString()==targetContext.packageName) {
                if(events.incrementAndGet()>128) overflow.set(true)
                else spoken.add(Spoken(e.eventTime,e.text.joinToString(" ")))
            }
        }
        try {
            launch(); waitForStableDock()
            explorationViewport("begin")
            fun expectSpoken(text:String,after:Long) {
                repeat(50) {
                    if(spoken.any { it.time>=after && it.text.contains(text,ignoreCase=true) }) return
                    SystemClock.sleep(52)
                }
                error("No native positive announcement witness: $text")
            }
            val beforeTool=SystemClock.uptimeMillis()
            touch("Cycle tool")
            expectSpoken("Build with earth",beforeTool)
            repeat(2){touch("Cycle tool")}
            val beforeMine=SystemClock.uptimeMillis()
            touch("Cycle tool")
            expectSpoken("Mine",beforeMine)
            descriptiveView("Earth, 8192 available")
            fun hasExactDescription():Boolean {
                val root=uiAutomation.rootInActiveWindow ?: return false
                if(root.packageName?.toString()!=targetContext.packageName) return false
                val queue=ArrayDeque<AccessibilityNodeInfo>()
                queue.add(root)
                var read=0
                while(queue.isNotEmpty() && read++<512) {
                    val e=queue.removeFirst()
                    if(e.isVisibleToUser && e.contentDescription?.toString()==description) return true
                    for(i in 0 until e.childCount.coerceAtMost(64)) e.getChild(i)?.let(queue::add)
                }
                return false
            }
            fun awaitStableNode(wanted:Boolean) {
                repeat(60) {
                    if(hasExactDescription()==wanted) return
                    SystemClock.sleep(45)
                }
                error("Expected stock-limit accessibility caption present=$wanted")
            }
            val rect=fieldRect()
            val tray=descriptiveView("Vesperwake inventory hotbar")
            val pos=IntArray(2); runOnMainSync { tray.getLocationOnScreen(pos) }
            val ax=rect.left+rect.width()*.78f
            val ay=minOf(rect.top+rect.height()*.77f,pos[1]-20f)
            check(ay>=rect.top+rect.height()*.63f)
            val use=button("Use")
            var began=0L
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { fingers ->
                fingers.down(5,ax,ay)
                fingers.move(5 to (ax to (ay+rect.height()*.15f)))
                requireRendered("native aim without Use") { it[7]==1.0 && it[8]==0.0 }
                check(!hasExactDescription())
                began=SystemClock.uptimeMillis()
                fingers.down(7,use.x,use.y)
                val first=requireRendered("native Aim and Use both held") { it[7]==1.0 && it[8]==1.0 }
                awaitStableNode(true)
                var tick=first[4]
                repeat(30) {
                    val next=requireRendered("advancing worker tick with both native pointers held") {
                        it[7]==1.0 && it[8]==1.0 && it[4]>tick
                    }
                    tick=next[4]
                }
                check(tick-first[4]>=30.0)
                awaitStableNode(true)
                descriptiveView("Earth, 8192 available")
                fingers.up(7)
                requireRendered("Use released while true Aim remained") { it[7]==1.0 && it[8]==0.0 }
                awaitStableNode(false)
                fingers.up(5)
            }
            val ended=SystemClock.uptimeMillis()
            SystemClock.sleep(180)
            run {
                check(!overflow.get() && spoken.none {
                    it.time in began..ended && it.text.contains("Earth full.",ignoreCase=true)
                }) { "Held stock refusal generated an unsolicited announcement" }
                val positive=SystemClock.uptimeMillis()
                touch("Cycle tool")
                expectSpoken("Build with earth",positive)
            }
            touch("Info"); target("Field diagnostics"); dismissDialog("Field diagnostics","Jump")
            awaitStableNode(false)
            val old=checkNotNull(resumed)
            runOnMainSync { old.recreate() }
            val until=SystemClock.uptimeMillis()+8_000L
            while((resumed==null || resumed===old) && SystemClock.uptimeMillis()<until) SystemClock.sleep(50)
            check(resumed!=null && resumed!==old)
            val verified=awaitSlot(slot.basename,"one unchanged edit and full Earth stock after reopen") {
                it.count(earth)==Sandbox.MAX_EDITS && it.tile(0,11)==earth
            }
            check(verified.bytes.size==fixture.size &&
                verified.bytes.copyOfRange(57,70).contentEquals(fixture.copyOfRange(57,70)))
            check(prefs.getString("active",null)==slot.name)
            explorationViewport("end")
            checkpoint("real-held-mining-refusal-focus-no-unwanted-voice-reopen-stock-and-edit")
        } finally {
            uiAutomation.setOnAccessibilityEventListener(null)
        }
    }

    private fun verifySurveyEntry() {
        val proof=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        MenuClockProbe.attach(proof)
        try {
            launch(); button("Jump"); waitForStableDock()
            fun awaitClock(label:String,predicate:(MenuClockObservation)->Boolean):MenuClockObservation {
                repeat(72) {
                    proof.get()?.let { if(predicate(it)) return it }
                    SystemClock.sleep(65)
                }
                error("No world clock evidence for $label")
            }
            val initial=awaitClock("active field"){!it.paused && it.tick>=4}
            touch("Info"); target("Field diagnostics")
            val held=awaitClock("field modal pause"){it.paused && it.modalRevision>initial.modalRevision}
            dialogAction("Journal"); target("Field journal")
            dialogAction("Survey table"); target("Blueprint preview, not an active world")
            runOnMainSync { checkSurveySpecimenGeometryForSmoke(checkNotNull(resumed)) }
            repeat(6) {
                val now=proof.get()
                check(now?.paused==true && now.tick==held.tick && now.modalRevision==held.modalRevision)
                SystemClock.sleep(70)
            }
            capture("genesis-survey-table-dev.png")
            dialogAction("Journal"); target("Field journal")
            dismissDialog("Field journal","Jump")
            val resumed=awaitClock("one normal resume tick"){!it.paused && it.firstResumeAfter>=0}
            check(resumed.firstResumeBefore==held.tick && resumed.firstResumeAfter==held.tick+1)
            requireRendered("Survey closed with neutral gameplay controls") {
                it[4]>held.tick && it[6]==0.0 && it[7]==0.0 && it[8]==0.0
            }
            checkpoint("read-only-blueprint-held-world-clock-through-native-entry")
        } finally { MenuClockProbe.detach(proof) }
    }
    private fun verifyPackEquip() {
        runOnMainSync { qualifyPackEquipWrapping(targetContext) }
        val proof=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        MenuClockProbe.attach(proof)
        try {
            launch(); button("Jump"); waitForStableDock()
            descriptiveView("Moss, 0 available")
            fun exact(label:String):AccessibilityNodeInfo {
                repeat(60) {
                    val top=uiAutomation.rootInActiveWindow
                    val nodes=ArrayDeque<AccessibilityNodeInfo>()
                    if(top?.packageName?.toString()==targetContext.packageName) nodes.add(top)
                    var count=0
                    while(nodes.isNotEmpty() && count++<512) {
                        val node=nodes.removeFirst()
                        if(node.isVisibleToUser && node.text?.toString()?.equals(label,ignoreCase=true)==true) return node
                        for(i in 0 until node.childCount.coerceAtMost(64)) node.getChild(i)?.let { nodes.add(it) }
                    }
                    SystemClock.sleep(100L)
                }
                error("No visible exact Equip control: $label")
            }
            fun tapExact(label:String) {
                val node=exact(label)
                val bounds=Rect(); node.getBoundsInScreen(bounds)
                check(node.isEnabled && !bounds.isEmpty)
                pointTap(PointF(bounds.exactCenterX(),bounds.exactCenterY()))
            }
            touch("Craft"); target("Fieldwork")
            val timeout=SystemClock.uptimeMillis()+5_000L
            while(proof.get()?.paused!=true && SystemClock.uptimeMillis()<timeout) SystemClock.sleep(40L)
            val frozen=checkNotNull(proof.get())
            check(frozen.paused)
            fun unchanged(phase:String) {
                val current=checkNotNull(proof.get())
                check(current.paused && current.tick==frozen.tick && current.modalRevision==frozen.modalRevision) {
                    "$phase released or advanced the modal worker: $current vs $frozen"
                }
            }
            tapExact("Field Pack"); target("Survey stock")
            fun stageMoss() {
                tapExact("Equip from pack")
                exact("Mine · Field pick · Current")
                check(!exact("Equip").isEnabled)
                tapExact("Moss · 0 available")
                repeat(30) {
                    if(exact("Equip").isEnabled) return
                    SystemClock.sleep(35L)
                }
                error("Native selection did not enable Equip")
            }
            stageMoss(); unchanged("staged first selection")
            tapExact("Cancel"); target("Survey stock"); unchanged("cancelled selection")
            stageMoss(); unchanged("staged selection before native Back")
            dismissDialog("Equip from pack","Workshop")
            target("Survey stock"); unchanged("native Back returned to Field Pack")
            stageMoss(); unchanged("staged selection before explicit Equip")
            tapExact("Equip"); target("Survey stock"); unchanged("explicit selection")
            tapExact("Equip from pack")
            exact("Moss · 0 available · Current"); check(!exact("Equip").isEnabled)
            tapExact("Cancel"); target("Survey stock"); unchanged("selected mode inspected")
            dismissDialog("Field Pack","Jump")
            val moss=descriptiveView("Moss, 0 available, selected")
            runOnMainSync { check(moss.isSelected) }
            requireRendered("modal input did not reach gameplay") {
                it[4]>frozen.tick && it[6]==0.0 && it[7]==0.0 && it[8]==0.0
            }
            checkpoint("native-pack-equip-cancel-and-explicit-moss-selection-kept-modal-input-neutral")
        } finally { MenuClockProbe.detach(proof) }
    }

    private fun seedBuildCommitMoss() {
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.TWO
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        val folder=targetContext.filesDir
        check(BuildConfig.DEBUG && !prefs.contains("active") && checkNotNull(folder.list()).none { file ->
            com.shamelessabyss.vesperwake.core.WorldSlot.entries.any { file.startsWith(it.basename) }
        }) { "Build-commit smoke requires fresh disposable app data" }
        val stage=Sandbox.begin(8L)
        val tile=com.shamelessabyss.vesperwake.core.Tile.MOSS
        val ray=com.shamelessabyss.vesperwake.core.ToolRay
        val mossCell=com.shamelessabyss.vesperwake.core.ToolRay.Cell(0,10)
        repeat(20) { stage.tick() }
        val required=stage.requiredMiningTicks(tile)
        check(required>0 && stage.tile(0,10)==tile)
        repeat(required) { step ->
            check(ray.trace(stage.x,stage.y,0.0,1.0,1.0,stage::tile).mine==mossCell)
            val expected=if(step+1==required) com.shamelessabyss.vesperwake.core.MineResult.MINED
                else com.shamelessabyss.vesperwake.core.MineResult.WORKING
            check(stage.workMine(0,10)==expected)
            stage.tick()
        }
        repeat(20) { stage.tick() }
        check(stage.count(tile)==1)
        val encoded=stage.encode()
        // Prove this fixed native fixture supports two deliberate attempts aimed straight up.
        // Mutate only a decoded test clone; the saved seed starts with one carried Moss.
        val checkStage=Sandbox.decode(encoded)
        val target=checkNotNull(ray.trace(checkStage.x,checkStage.y,0.0,-1.0,1.0,checkStage::tile).build)
        check(checkStage.placeWithResult(target.x,target.y,tile)===com.shamelessabyss.vesperwake.core.PlacementResult.Placed)
        val second=checkNotNull(ray.trace(checkStage.x,checkStage.y,0.0,-1.0,1.0,checkStage::tile).build)
        check(checkStage.placeWithResult(second.x,second.y,tile)==
            com.shamelessabyss.vesperwake.core.PlacementResult.Rejected(com.shamelessabyss.vesperwake.core.PlacementStatus.NO_STOCK))
        val file=File(folder,slot.basename)
        java.nio.channels.FileChannel.open(file.toPath(),java.nio.file.StandardOpenOption.CREATE_NEW,
            java.nio.file.StandardOpenOption.WRITE).use { channel ->
            val data=java.nio.ByteBuffer.wrap(encoded)
            while(data.hasRemaining()) check(channel.write(data)>0)
            channel.force(true)
        }
        check(decoded(slot.basename)?.world?.count(tile)==1)
        check(prefs.edit().putString("active",slot.name).commit())
    }

    private fun verifyBuildTarget(commit:Boolean=false) {
        if(commit) seedBuildCommitMoss()
        val initialStock=if(commit) 1 else 0
        launchFieldFixture(); button("Jump"); waitForStableDock()
        val field=descriptiveView("Vesperwake world")
        val proof=java.util.concurrent.atomic.AtomicReference<DrawnBuildPreview>()
        runOnMainSync { field.setTag(R.id.vesper_build_target_proof,proof) }
        try {
            val cell=descriptiveView("Moss, $initialStock available")
            val where=IntArray(2)
            runOnMainSync {
                check(cell.isShown && cell.isAttachedToWindow)
                cell.getLocationOnScreen(where)
                where[0]+=cell.width/2; where[1]+=cell.height/2
            }
            pointTap(PointF(where[0].toFloat(),where[1].toFloat()))
            descriptiveView("Moss, $initialStock available, selected")
            fun awaitDraw(label:String,passes:(DrawnBuildPreview)->Boolean):DrawnBuildPreview {
                repeat(72) {
                    proof.get()?.let { if(passes(it)) return it }
                    SystemClock.sleep(65L)
                }
                error("No rendered build witness for $label; last=${proof.get()}")
            }
            val moss=com.shamelessabyss.vesperwake.core.Tile.MOSS
            val empty=com.shamelessabyss.vesperwake.core.PlacementStatus.NO_STOCK
            val noStockHint="Moss · none carried"
            fun mossIdle(w:DrawnBuildPreview,stock:Int)=w.material==moss && w.stock==stock &&
                w.x==null && w.y==null && w.status==null && w.committedTick==null &&
                w.hint==if(stock==0) noStockHint else "Aim to place moss"
            val idle=awaitDraw("selected Moss, no target before Aim"){mossIdle(it,initialStock)}
            waitForStableDock()
            val rect=fieldRect()
            val tray=descriptiveView("Vesperwake inventory hotbar")
            val trayTop=IntArray(2); runOnMainSync { tray.getLocationOnScreen(trayTop) }
            val x=rect.left+rect.width()*.78f
            val y=minOf(rect.top+rect.height()*.83f,trayTop[1]-24f)
            check(y>=rect.top+rect.height()*.63f)
            var lastAim=idle
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { fingers ->
                fingers.down(5,x,y)
                fingers.move(5 to (if(commit) x to (y-rect.height()*.15f) else (x+rect.width()*.16f) to y))
                witnessThumb(false,true,AtomicBoolean(false))
                lastAim=awaitDraw("aimed Moss resolved against worker stock, with no receipt from preview") {
                    it.material==moss && it.tick>idle.tick && it.x!=null && it.y!=null &&
                        it.stock==initialStock && it.committedTick==null &&
                        if(commit) it.status==com.shamelessabyss.vesperwake.core.PlacementStatus.READY
                        else it.status==empty && it.hint==noStockHint
                }
                if(commit) {
                    fun pressUse()=clickNativeAction("Use",byDescription=true)
                    pressUse()
                    val accepted=awaitDraw("deliberate Use succeeded, spent exactly one earned Moss") {
                        it.stock==0 && it.committed==true && it.committedStatus==null &&
                            it.committedTick!=null && it.committedCaption=="Placed Moss"
                    }
                    val expiry=checkNotNull(accepted.committedTick)+120L
                    awaitDraw("receipt expired while Aim remained an unpaid preview") {
                        it.tick>=expiry && it.stock==0 && it.status==empty && it.committedTick==null
                    }
                    pressUse()
                    val refused=awaitDraw("second deliberate Use was authoritatively denied for no Moss") {
                        it.stock==0 && it.committed==false && it.committedStatus==empty &&
                            it.committedTick!=null && it.committedCaption=="No Moss carried"
                    }
                    lastAim=refused
                    capture("genesis-build-commit-moss-refused.png")
                } else capture("genesis-build-target-moss-no-stock.png")
                // Field diagnostics now lives under Pause. Use real native accessibility clicks;
                // a second raw DOWN would not belong to the existing single-finger input stream.
                openNativeFieldDiagnostics()
                awaitDraw("dialog immediately suppressed the aimed reticle and receipt"){mossIdle(it,0)}
                fingers.up(5)
            }
            dismissDialog("Field diagnostics","Jump")
            awaitDraw("fresh gameplay frame had no stale reticle or receipt") {
                it.tick>lastAim.tick && mossIdle(it,0)
            }
            descriptiveView("Moss, 0 available, selected")
            requireRendered("modal cancelled Aim, did not Use") { it[6]==0.0 && it[7]==0.0 && it[8]==0.0 }
            checkpoint(if(commit) "real-build-use-displayed-accepted-expired-and-refused-receipts"
                else "real-moss-aim-resolved-no-stock-and-menu-removed-the-build-reticle")
        } finally {
            runOnMainSync { field.setTag(R.id.vesper_build_target_proof,null) }
        }
    }

    /** Earns setup stock through real core mining, then performs one native construction. */
    private fun verifySwitchbackWorld(prisma:Boolean=false) {
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.TWO
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        val folder=targetContext.filesDir
        val expectedProfile=com.shamelessabyss.vesperwake.core.ControlProfile(autoMine=prisma,stickJump=false)
        check(BuildConfig.DEBUG && !prefs.contains("active") &&
            ControlStore(targetContext).read()==expectedProfile &&
            checkNotNull(folder.list()).none { name ->
                com.shamelessabyss.vesperwake.core.WorldSlot.entries.any { name.startsWith(it.basename) }
            }) { "Switchback smoke needs fresh disposable debug app data" }
        val tile=com.shamelessabyss.vesperwake.core.Tile.STONE
        val moss=com.shamelessabyss.vesperwake.core.Tile.MOSS
        val ray=com.shamelessabyss.vesperwake.core.ToolRay
        val stage=Sandbox.begin(-117)
        repeat(40) { stage.tick() }
        fun earn(x:Int,y:Int,vertical:Boolean=false) {
            val elapsed=stage.requiredMiningTicks(stage.tile(x,y))
            check(elapsed>0)
            repeat(elapsed) { i ->
                stage.tick()
                val dx=if(vertical) 0.0 else x+.5-stage.x
                val dy=if(vertical) 1.0 else y+.5-stage.y
                check(ray.trace(stage.x,stage.y,dx,dy,1.0,stage::tile).mine==com.shamelessabyss.vesperwake.core.ToolRay.Cell(x,y))
                check(stage.workMine(x,y)==if(i+1==elapsed) com.shamelessabyss.vesperwake.core.MineResult.MINED
                    else com.shamelessabyss.vesperwake.core.MineResult.WORKING)
            }
        }
        for(y in 9..16) { earn(3,y,true); repeat(45) { stage.tick() } }
        earn(1,21)
        check(stage.x==3.5 && stage.clockTicks==481L && stage.count(tile)==4 && stage.count(moss)==1)
        check(stage.switchbackCheck(2,21,-1)==com.shamelessabyss.vesperwake.core.SwitchbackStatus.READY)
        check(ray.trace(stage.x,stage.y,-1.0,.7,.7,stage::tile).build==com.shamelessabyss.vesperwake.core.ToolRay.Cell(2,21))
        val cells=setOf(2 to 21,1 to 21,1 to 20)
        fun journal(bytes:ByteArray):Set<Triple<Int,Int,Int>> {
            val count=java.nio.ByteBuffer.wrap(bytes).getInt(57)
            check(count in 0..Sandbox.MAX_EDITS)
            return craftEditJournal(bytes,count).toSet().also { check(it.size==count) }
        }
        val before=stage.encode()
        val baseline=journal(before)
        check(baseline.any { it.first==1 && it.second==21 }) // natural stone was actually mined
        val expected=baseline.filterNot { (x,y,_) -> (x to y) in cells }.toMutableSet()
        expected.add(Triple(2,21,tile.ordinal)); expected.add(Triple(1,20,tile.ordinal))
        check(expected.size==baseline.size+1)
        java.nio.file.Files.write(File(folder,slot.basename).toPath(),before,java.nio.file.StandardOpenOption.CREATE_NEW)
        check(prefs.edit().putString("active",slot.name).commit())
        checkpoint("switchback-native-earned-canonical-fixture-before-painter")
        // Keep the detached Android painter gate on main, but report assertion
        // details through the instrumentation result instead of killing the process.
        val canvasResult=java.util.concurrent.atomic.AtomicReference<Result<Unit>>()
        runOnMainSync { canvasResult.set(runCatching { verifySwitchbackCanvas() }) }
        checkNotNull(canvasResult.get()).getOrThrow()
        checkpoint("switchback-native-detached-canvas-pass")
        launch(); button("Jump"); waitForStableDock()
        val world=descriptiveView("Vesperwake world")
        val proof=java.util.concurrent.atomic.AtomicReference<DrawnSwitchbackProof>()
        val prismaProof=java.util.concurrent.atomic.AtomicReference<DrawnPrisma>()
        runOnMainSync {
            world.setTag(R.id.vesper_switchback_proof,proof)
            if(prisma) world.setTag(R.id.vesper_prisma_proof,prismaProof)
        }
        fun prismaDraw(why:String,passes:(DrawnPrisma)->Boolean):DrawnPrisma {
            val limit=SystemClock.uptimeMillis()+8_000L
            while(SystemClock.uptimeMillis()<limit) {
                prismaProof.get()?.let { if(passes(it)) return it }
                SystemClock.sleep(50L)
            }
            error("No Prisma Switchback witness for $why: ${prismaProof.get()}")
        }
        fun canonicalSnapshot():ByteArray {
            // Read and encode only on the existing world lane. Pausing here would reset
            // the held-aim fence and invalidate the regression's transition witness.
            val owner=world.javaClass
            val worker=owner.getDeclaredField("thread").apply { isAccessible=true }
                .get(world) as java.util.concurrent.ExecutorService
            val member=owner.getDeclaredField("world").apply { isAccessible=true }
            return worker.submit(java.util.concurrent.Callable {
                checkNotNull(member.get(world) as? Sandbox).encode()
            }).get(6L,java.util.concurrent.TimeUnit.SECONDS)
        }
        val footprint=com.shamelessabyss.vesperwake.core.SwitchbackPreviewLease.Footprint(2,21,-1)
        fun draw(why:String,pollMs:Long=50L,passes:(DrawnSwitchbackProof)->Boolean):DrawnSwitchbackProof {
            val limit=SystemClock.uptimeMillis()+8_000L
            while(SystemClock.uptimeMillis()<limit) {
                proof.get()?.let { if(passes(it)) return it }
                SystemClock.sleep(pollMs)
            }
            error("No switchback draw witness for $why: ${proof.get()}")
        }
        fun exactUse():AccessibilityNodeInfo {
            repeat(60) {
                val root=uiAutomation.rootInActiveWindow
                val nodes=ArrayDeque<AccessibilityNodeInfo>()
                if(root?.packageName?.toString()==targetContext.packageName) nodes.add(root)
                var seen=0
                while(nodes.isNotEmpty() && seen++<512) {
                    val node=nodes.removeFirst()
                    if(node.isVisibleToUser && node.contentDescription?.toString()=="Use") return node
                    for(i in 0 until node.childCount.coerceAtMost(64)) node.getChild(i)?.let { nodes.add(it) }
                }
                SystemClock.sleep(100L)
            }
            error("No visible native action with exact Use accessibility label")
        }
        fun use(node:AccessibilityNodeInfo) {
            check(node.packageName?.toString()==targetContext.packageName &&
                node.isVisibleToUser && node.isEnabled && node.isClickable &&
                node.contentDescription?.toString()=="Use" &&
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Native Use action unavailable" }
        }
        fun chooseFieldwork() {
            touch("Craft"); target("Fieldwork")
            val rowLabel="Switchback Step: 3 Stone · two treads"
            var chosen=false
            for(attempt in 0 until 12) {
                val row=find(rowLabel)
                if(row!=null) {
                    check(row.isEnabled && row.isClickable && row.text?.toString()==rowLabel &&
                        row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    chosen=true
                    break
                }
                val root=uiAutomation.rootInActiveWindow
                if(root?.packageName?.toString()==targetContext.packageName) {
                    val nodes=ArrayDeque<AccessibilityNodeInfo>(); nodes.add(root)
                    var seen=0
                    while(nodes.isNotEmpty() && seen++<384) {
                        val node=nodes.removeFirst()
                        if(node.isVisibleToUser && node.isScrollable &&
                            node.className?.toString()==android.widget.ListView::class.java.name &&
                            node.actionList.any { it.id==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }) {
                            check(node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                            break
                        }
                        for(i in 0 until node.childCount.coerceAtMost(48)) node.getChild(i)?.let{nodes.add(it)}
                    }
                }
                SystemClock.sleep(110L)
            }
            check(chosen) { "No visible enabled Switchback Fieldwork row" }
            button("Jump"); waitForStableDock()
        }
        fun aim(fingers:TouchSession) {
            val r=fieldRect()
            val tray=descriptiveView("Vesperwake inventory hotbar")
            val pos=IntArray(2)
            runOnMainSync { tray.getLocationOnScreen(pos) }
            val free=(pos[1]-r.top).coerceIn(1,r.height()).toFloat()
            val density=world.resources.displayMetrics.density
            val radius=minOf(53f*density,r.width()*.14f,free*.17f)
            val x=r.left+r.width()*.80f
            val y=r.top+free*.74f
            val dx=-.56f*radius
            val dy=-.70f*dx
            check(free>=144f*density && y+dy<pos[1] && x+dx>r.left)
            fingers.down(5,x,y)
            fingers.move(5 to ((x+dx) to (y+dy)))
            witnessThumb(false,true,java.util.concurrent.atomic.AtomicBoolean(false))
        }
        fun readyAfter(tick:Long)=draw("full ready three-cell preview, without spending",pollMs=8L) {
            it.tick>tick && it.armed && it.drawn==footprint && it.stone==4 && it.accepted==null
        }
        try {
            chooseFieldwork()
            val inert=draw("explicit arming without aim") {
                it.armed && it.drawn==null && it.stone==4 && it.accepted==null
            }
            use(exactUse())
            val unpaid=draw("Use without a drawn footprint retained stock and arm") {
                it.tick>=inert.tick+2 && it.armed && it.drawn==null && it.stone==4 && it.accepted==null
            }
            checkpoint("switchback-native-no-preview-use-inert")
            val canceled=TouchSession { uiAutomation.injectInputEvent(it,true) }.use { fingers ->
                aim(fingers)
                // No UP is sent. TouchSession's finally emits a real touchscreen ACTION_CANCEL.
                readyAfter(unpaid.tick)
            }
            val disarmed=draw("native Cancel removed arm and exact draw stamp without spending") {
                it.tick>canceled.tick && !it.armed && it.drawn==null && it.stone==4 && it.accepted==null
            }
            witnessThumb(false,false,java.util.concurrent.atomic.AtomicBoolean(false))
            checkpoint("switchback-native-action-cancel-cleared-ready-preview")
            chooseFieldwork()
            val receipt=TouchSession { uiAutomation.injectInputEvent(it,true) }.use { fingers ->
                aim(fingers)
                // Traverse accessibility before the next presented frame so lookup time
                // cannot consume the four-tick lease. Send exactly one native Use.
                val node=exactUse()
                val shown=readyAfter(maxOf(disarmed.tick,checkNotNull(proof.get()).tick))
                use(node)
                val accepted=draw("one native Use committed exact drawn footprint") {
                    it.accepted==footprint && (it.acceptedTick ?: -1L)>=shown.tick && it.stone==1
                }
                if(prisma) {
                    requireRendered("Switchback completion fences the still-held aim") {
                        it[6]==0.0 && it[7]==1.0 && it[8]==0.0
                    }
                    val transition=prismaDraw("completed Step released contextual mode") {
                        it.tick>=checkNotNull(accepted.acceptedTick) && it.mineMode && !it.contextual && it.stone==1
                    }
                    val held=prismaDraw("twenty-four ticks after actual Step completion, same contact held") {
                        it.tick>=transition.tick+24
                    }
                    check(held.terrainEpoch==transition.terrainEpoch && held.moss==transition.moss &&
                        held.earth==transition.earth && held.stone==transition.stone && held.lumen==transition.lumen &&
                        transition.miningProgress==0f && held.miningProgress==0f) {
                        "Held aim mined after Switchback: $transition -> $held"
                    }
                    requireRendered("same held thumb remains fenced after twenty-four ticks") {
                        it[6]==0.0 && it[7]==1.0 && it[8]==0.0
                    }
                    val canonical=canonicalSnapshot()
                    val paid=Sandbox.decode(canonical)
                    check(paid.seed==stage.seed && paid.clockTicks>=held.tick &&
                        paid.count(tile)==1 && paid.count(moss)==1 && cells.all { (x,y)->paid.tile(x,y)==tile })
                    for(material in com.shamelessabyss.vesperwake.core.Tile.entries)
                        check(paid.count(material)==stage.count(material)-(if(material==tile) 3 else 0))
                    check(journal(canonical)==expected) { "Held Switchback changed the exact canonical terrain journal" }
                    check(ray.trace(paid.x,paid.y,-1.0,.7,.7,paid::tile).mine==
                        com.shamelessabyss.vesperwake.core.ToolRay.Cell(2,21))
                    File(folder,"prisma-switchback-canonical.bin").writeBytes(canonical)
                    capture("prisma-switchback-held.png")
                    checkpoint("prisma-switchback-held-24-post-transition-ticks-canonical-world")
                    fingers.up(5)
                    requireRendered("full aim release rearms automatic mining after Step") {
                        it[6]==0.0 && it[7]==0.0 && it[8]==0.0
                    }
                    aim(fingers) // A fresh DOWN and deflection, into the actual paid Stone.
                    requireRendered("fresh aim after Step authorizes automatic mining") {
                        it[6]==0.0 && it[7]==1.0 && it[8]==1.0
                    }
                    val mined=prismaDraw("fresh aim actually mines placed Stone and earns inventory") {
                        it.tick>held.tick && it.terrainEpoch>held.terrainEpoch && it.stone==2
                    }
                    fingers.up(5)
                    requireRendered("release stops the reacquired automatic action") {
                        it[6]==0.0 && it[7]==0.0 && it[8]==0.0
                    }
                    val afterBytes=canonicalSnapshot()
                    val after=Sandbox.decode(afterBytes)
                    check(after.clockTicks>=mined.tick && after.tile(2,21)!=tile && after.count(tile)==2 &&
                        after.tile(1,21)==tile && after.tile(1,20)==tile && journal(afterBytes)!=expected)
                    check(mined.moss==held.moss && mined.earth==held.earth && mined.lumen==held.lumen)
                    File(folder,"prisma-switchback-mined.bin").writeBytes(afterBytes)
                    File(folder,"prisma-switchback-runtime.txt").writeText(
                        "seed=-117\nprofile=$expectedProfile\ntransition=$transition\nheld=$held\nmined=$mined\n"+
                            "canonicalJournal=$expected\nminedJournal=${journal(afterBytes)}\n")
                    capture("prisma-switchback-reacquired.png")
                    checkpoint("prisma-switchback-fresh-aim-mined-real-placed-stone")
                } else fingers.up(5)
                accepted
            }
            if(prisma) return // Canonical pre-mining check above; legacy save gate below remains exact.
            checkpoint("switchback-native-drawn-exact-three-stone-commit")
            descriptiveView("Stone, 1 available")
            if(switchbackEvidence) {
                fun settledScene() {
                    runOnMainSync {
                        check(world.isAttachedToWindow && world.isShown && world.hasWindowFocus() &&
                            resumed is MainActivity && world.getTag(R.id.vesper_switchback_proof)===proof)
                        val current=checkNotNull(proof.get())
                        check(current.accepted==footprint && current.acceptedTick==receipt.acceptedTick &&
                            current.stone==1 && !current.armed && current.drawn==null)
                    }
                }
                settledScene()
                capture("genesis-switchback-world.png")
                settledScene()
                checkpoint("switchback-native-committed-scene-captured")
            }
            runOnMainSync { check(checkNotNull(resumed).moveTaskToBack(true)) }
            val saved=awaitSlot(slot.basename,"Switchback pause save, exact paid footprint") {
                it.seed==stage.seed && it.clockTicks>=checkNotNull(receipt.acceptedTick) &&
                    it.count(tile)==1 && it.count(moss)==1 && cells.all { (x,y)->it.tile(x,y)==tile }
            }
            check(journal(saved.bytes)==expected) { "Switchback did not preserve the exact unrelated terrain journal" }
            checkpoint("switchback-native-canonical-save-readback")
        } finally {
            runOnMainSync {
                world.setTag(R.id.vesper_switchback_proof,null)
                if(prisma) world.setTag(R.id.vesper_prisma_proof,null)
            }
        }
    }

    private fun verifyHeldBuildTouch() {
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.TWO
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        val tools=ControlStore(targetContext)
        check(BuildConfig.DEBUG && !prefs.contains("active") && !tools.read().holdBuildAim &&
            checkNotNull(targetContext.filesDir.list()).none { file ->
                com.shamelessabyss.vesperwake.core.WorldSlot.entries.any { file.startsWith(it.basename) }
            }) { "Held-build smoke needs fresh disposable app data" }
        val earth=com.shamelessabyss.vesperwake.core.Tile.EARTH
        val stage=Sandbox.begin(8L)
        val ray=com.shamelessabyss.vesperwake.core.ToolRay
        repeat(20){stage.tick()}
        fun mineDown(tile:com.shamelessabyss.vesperwake.core.Tile) {
            val hit=checkNotNull(ray.trace(stage.x,stage.y,0.0,1.0,1.0,stage::tile).mine)
            check(stage.tile(hit.x,hit.y)==tile)
            repeat(stage.requiredMiningTicks(tile)) { i ->
                val expected=if(i+1==stage.requiredMiningTicks(tile)) com.shamelessabyss.vesperwake.core.MineResult.MINED
                    else com.shamelessabyss.vesperwake.core.MineResult.WORKING
                check(stage.workMine(hit.x,hit.y)==expected)
                stage.tick()
            }
            repeat(20){stage.tick()}
        }
        mineDown(com.shamelessabyss.vesperwake.core.Tile.MOSS)
        repeat(2){mineDown(earth)}
        val witness=checkNotNull(ray.trace(stage.x,stage.y,0.0,-1.0,.8,stage::tile).build)
        check(stage.count(earth)==2 && stage.placementCheck(witness.x,witness.y,earth)==
            com.shamelessabyss.vesperwake.core.PlacementStatus.READY)
        val save=File(targetContext.filesDir,slot.basename)
        java.nio.file.Files.write(save.toPath(),stage.encode(),java.nio.file.StandardOpenOption.CREATE_NEW)
        check(prefs.edit().putString("active",slot.name).commit())
        tools.write(tools.read().copy(holdBuildAim=true))
        launch(); button("Jump"); waitForStableDock()
        explorationViewport("begin")
        touch("Cycle tool") // The ordinary tap must still cycle Mine to Earth with opt-in enabled.
        descriptiveView("Earth, 2 available, selected")
        val field=descriptiveView("Vesperwake world")
        val proof=java.util.concurrent.atomic.AtomicReference<DrawnBuildPreview>()
        runOnMainSync { field.setTag(R.id.vesper_build_target_proof,proof) }
        try {
            fun rendered(label:String,passes:(DrawnBuildPreview)->Boolean):DrawnBuildPreview {
                repeat(60) {
                    proof.get()?.let { if(passes(it)) return it }
                    SystemClock.sleep(42)
                }
                error("No held-build renderer witness for $label: ${proof.get()}")
            }
            val rect=fieldRect()
            val tray=descriptiveView("Vesperwake inventory hotbar")
            val trayTop=IntArray(2); runOnMainSync { tray.getLocationOnScreen(trayTop) }
            val x=rect.left+rect.width()*.78f
            val y=minOf(rect.top+rect.height()*.83f,trayTop[1]-24f)
            check(y>=rect.top+rect.height()*.63f)
            val tool=button("Cycle tool")
            var aimed:DrawnBuildPreview?=null
            TouchSession { uiAutomation.injectInputEvent(it,true) }.use { fingers ->
                fingers.down(5,x,y)
                fingers.move(5 to (x to (y-rect.height()*.16f)))
                aimed=rendered("right-thumb ready, no placement") {
                    it.material==earth && it.stock==2 && it.x!=null && it.y!=null &&
                        it.status==com.shamelessabyss.vesperwake.core.PlacementStatus.READY && it.committedTick==null
                }
                fingers.down(7,tool.x,tool.y)
                SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout().toLong()+160L)
                fingers.up(7)
                fingers.up(5)
            }
            val latch=checkNotNull(aimed)
            requireRendered("live aim released while held reticle remains") { it[7]==0.0 && it[4]>latch.tick }
            rendered("same target, no EARTH spent by long-press") {
                it.tick>latch.tick && it.material==earth && it.x==latch.x && it.y==latch.y && it.stock==2 &&
                    it.status==com.shamelessabyss.vesperwake.core.PlacementStatus.READY && it.committedTick==null
            }
            dialogAction("Use")
            rendered("one explicit use placed Earth") {
                it.material==earth && it.stock==1 && it.committed==true && it.committedCaption=="Placed Earth"
            }
            dialogAction("Use") // With no new aim, a second Use must not change the world.
            openSurvey(); target("A Light to Come Back To")
            dismissDialog("A Light to Come Back To","Jump")
            requireRendered("held build left normal input neutral after modal") { it[6]==0.0 && it[7]==0.0 && it[8]==0.0 }
            val old=checkNotNull(resumed)
            runOnMainSync { old.recreate() }
            val until=SystemClock.uptimeMillis()+8_000L
            while((resumed==null || resumed===old) && SystemClock.uptimeMillis()<until) SystemClock.sleep(50)
            check(resumed!=null && resumed!==old) { "Build hold test activity did not recreate" }
            val cx=checkNotNull(latch.x); val cy=checkNotNull(latch.y)
            awaitSlot(slot.basename,"verified actual held placement, no second spend") {
                it.count(earth)==1 && it.tile(cx,cy)==earth
            }
            descriptiveView("Earth, 1 available")
            explorationViewport("end")
            checkpoint("real-split-touch-tool-long-press-once-held-build-exact-placed-tile")
        } finally { runOnMainSync { field.setTag(R.id.vesper_build_target_proof,null) } }
    }

    private fun verifyScaffoldCheck() {
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.TWO
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        val folder=targetContext.filesDir
        check(BuildConfig.DEBUG && !prefs.contains("active") && checkNotNull(folder.list()).none { f ->
            com.shamelessabyss.vesperwake.core.WorldSlot.entries.any { f.startsWith(it.basename) }
        }) { "Scaffold verification requires fresh disposable app data" }
        val world=Sandbox.begin(com.shamelessabyss.vesperwake.core.FirstLightRoute.SEED)
        val ray=com.shamelessabyss.vesperwake.core.ToolRay
        val earth=com.shamelessabyss.vesperwake.core.Tile.EARTH
        repeat(9) { world.tick(com.shamelessabyss.vesperwake.core.Input(1)) }
        val x=kotlin.math.floor(world.x).toInt()
        check(x==-2)
        for(row in 8..12) {
            val expected=if(row==8) com.shamelessabyss.vesperwake.core.Tile.MOSS else earth
            check(world.tile(x,row)==expected)
            val work=world.requiredMiningTicks(expected)
            repeat(work) { i ->
                world.tick()
                check(ray.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine==com.shamelessabyss.vesperwake.core.ToolRay.Cell(x,row))
                check(world.workMine(x,row)==if(i==work-1) com.shamelessabyss.vesperwake.core.MineResult.MINED
                    else com.shamelessabyss.vesperwake.core.MineResult.WORKING)
            }
        }
        repeat(32) { world.tick() }
        check(world.craft(com.shamelessabyss.vesperwake.core.Recipe.PRESS_STONE))
        check(world.count(earth)==2)
        val bytes=world.encode()
        check(com.shamelessabyss.vesperwake.core.FirstLightScaffold.sample(world,earth).observation==
            com.shamelessabyss.vesperwake.core.FirstLightScaffold.Observation.ONE_STEP_WITNESS)
        check(world.encode().contentEquals(bytes))
        java.nio.channels.FileChannel.open(File(folder,slot.basename).toPath(),java.nio.file.StandardOpenOption.CREATE_NEW,
            java.nio.file.StandardOpenOption.WRITE).use { channel ->
            val data=java.nio.ByteBuffer.wrap(bytes)
            while(data.hasRemaining()) check(channel.write(data)>0)
            channel.force(true)
        }
        check(prefs.edit().putString("active",slot.name).commit())
        val clock=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        MenuClockProbe.attach(clock)
        try {
            launchFieldFixture(); button("Jump"); waitForStableDock()
            val held=descriptiveView("Earth, 2 available")
            val xy=IntArray(2)
            runOnMainSync { held.getLocationOnScreen(xy); xy[0]+=held.width/2;xy[1]+=held.height/2 }
            pointTap(PointF(xy[0].toFloat(),xy[1].toFloat()))
            descriptiveView("Earth, 2 available, selected")
            touch("Info"); target("Field diagnostics")
            val until=SystemClock.uptimeMillis()+4_000L
            while(clock.get()?.paused!=true && SystemClock.uptimeMillis()<until) SystemClock.sleep(35L)
            val hold=checkNotNull(clock.get()); check(hold.paused)
            dialogAction("Journal"); target("Field journal")
            dialogAction(SCAFFOLD_JOURNAL_ROW)
            target("One support placement was possible")
            target("Measured at world tick ${hold.tick}.")
            target("No blocks spent. Not a route or a safe-landing promise.")
            check(clock.get()?.let {it.paused && it.tick==hold.tick && it.modalRevision==hold.modalRevision}==true)
            dialogAction("Return to journal"); target("Field journal")
            check(clock.get()?.let {it.paused && it.tick==hold.tick && it.modalRevision==hold.modalRevision}==true)
            dismissDialog("Field journal","Jump")
            descriptiveView("Earth, 2 available, selected")
            requireRendered("scaffold check kept native controls neutral") { it[6]==0.0 && it[7]==0.0 && it[8]==0.0 }
            checkpoint("native-seed-six-scaffold-measured-one-step-without-spending-or-advancing-clock")
        } finally { MenuClockProbe.detach(clock) }
    }

    private fun verifyFirstFieldShift() {
        val proof=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        MenuClockProbe.attach(proof)
        try {
            launchFieldFixture(); button("Jump"); waitForStableDock()
            fun clock(label:String,test:(MenuClockObservation)->Boolean):MenuClockObservation {
                repeat(70) {
                    proof.get()?.let { if(test(it)) return it }
                    SystemClock.sleep(70L)
                }
                error("No world clock for $label: ${proof.get()}")
            }
            val pack=com.shamelessabyss.vesperwake.core.BackpackCatalog.fromStock(
                earth=0,moss=0,stone=0,lumen=0,ownsMossboundPick=false)
            fun checkGuide(mode:com.shamelessabyss.vesperwake.core.Tile,
                           step:com.shamelessabyss.vesperwake.core.FirstShiftGuide.Step) {
                val expected=com.shamelessabyss.vesperwake.core.FirstShiftGuide.read(pack,mode,false)
                check(expected.step==step)
                val before=clock("running field"){!it.paused && it.tick>=6L}
                touch("Info"); target("Field diagnostics")
                val frozen=clock("Info owns the world"){it.paused && it.modalRevision>before.modalRevision}
                dialogAction("Journal"); target("Field journal")
                dialogAction("First field shift")
                target(expected.title)
                target("Pack: Earth 0 · Stone 0 · Moss 0 · Lumen 0")
                target(expected.actionHint)
                target("Optional guidance. Explore in any order.")
                val held=checkNotNull(proof.get())
                check(held.paused && held.modalRevision==frozen.modalRevision && held.tick==frozen.tick)
                val destination=when(step) {
                    com.shamelessabyss.vesperwake.core.FirstShiftGuide.Step.GATHER_EARTH -> {
                        for(label in listOf("Open Field Pack","Open Survey","Open Workshop")) check(find(label)==null)
                        dialogAction("Return to journal"); target("Field journal")
                        "Field journal"
                    }
                    com.shamelessabyss.vesperwake.core.FirstShiftGuide.Step.SELECT_MINE -> {
                        check(find("Open Survey")==null && find("Open Workshop")==null)
                        dialogAction("Open Field Pack")
                        target("Survey stock"); target("No materials carried"); target("Equip from pack")
                        "Field Pack"
                    }
                    else->error("Unexpected starter fixture step $step")
                }
                val returned=checkNotNull(proof.get())
                check(returned.paused && returned.modalRevision==frozen.modalRevision && returned.tick==frozen.tick)
                dismissDialog(destination,"Jump")
                val after=clock("resumed after closing the destination panel") {
                    !it.paused && it.modalRevision>frozen.modalRevision && it.firstResumeAfter>=0L
                }
                check(after.firstResumeBefore==frozen.tick && after.firstResumeAfter==frozen.tick+1L)
            }
            checkGuide(com.shamelessabyss.vesperwake.core.Tile.AIR,
                com.shamelessabyss.vesperwake.core.FirstShiftGuide.Step.GATHER_EARTH)
            waitForStableDock()
            val moss=descriptiveView("Moss, 0 available")
            val center=IntArray(2)
            runOnMainSync {
                moss.getLocationOnScreen(center)
                center[0]+=moss.width/2; center[1]+=moss.height/2
            }
            pointTap(PointF(center[0].toFloat(),center[1].toFloat()))
            descriptiveView("Moss, 0 available, selected")
            val selectedAt=checkNotNull(proof.get()).tick
            clock("worker published selected Moss mode"){!it.paused && it.tick>selectedAt+1L}
            checkGuide(com.shamelessabyss.vesperwake.core.Tile.MOSS,
                com.shamelessabyss.vesperwake.core.FirstShiftGuide.Step.SELECT_MINE)
            descriptiveView("Moss, 0 available, selected")
            requireRendered("guide left gameplay controls neutral"){it[6]==0.0 && it[7]==0.0 && it[8]==0.0}
            checkpoint("optional-first-field-shift-routed-to-pack-without-equipping-or-releasing-modal")
        } finally { MenuClockProbe.detach(proof) }
    }

    private fun verifySpaceActivatesFocusedTool() {
        val game=checkNotNull(resumed)
        // Mine mode selects no material cell (the optional owned Pick is separate).
        val materials=listOf("Earth,","Moss,","Stone,","Lumen,").map(::descriptiveView)
        var tool:Button?=null
        var changedTool=false
        var touchMode=true
        runOnMainSync { touchMode=game.window.decorView.isInTouchMode }
        setInTouchMode(false)
        val downAt=SystemClock.uptimeMillis()
        fun packet(code:Int,action:Int)=KeyEvent(downAt,SystemClock.uptimeMillis(),action,code,0,0,
            KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_KEYBOARD)
        try {
            runOnMainSync {
                check(game.hasWindowFocus())
                check(materials.all { it.isShown && !it.isSelected }) { "Space proof must begin in Mine mode" }
                fun findTool(view:View):Button? {
                    if(view is Button && view.contentDescription?.toString()=="Cycle tool" && view.isShown) return view
                    if(view is ViewGroup) for(i in 0 until view.childCount) findTool(view.getChildAt(i))?.let { return it }
                    return null
                }
                val control=checkNotNull(findTool(game.window.decorView))
                tool=control
                check(control.requestFocus() && game.currentFocus===control)
                check(game.dispatchKeyEvent(packet(KeyEvent.KEYCODE_D,KeyEvent.ACTION_DOWN)))
                check(game.dispatchKeyEvent(packet(KeyEvent.KEYCODE_SPACE,KeyEvent.ACTION_DOWN)))
                check(game.dispatchKeyEvent(packet(KeyEvent.KEYCODE_SPACE,KeyEvent.ACTION_UP)))
                check(game.dispatchKeyEvent(packet(KeyEvent.KEYCODE_D,KeyEvent.ACTION_UP)))
            }
            descriptiveView("Earth, 0 available, selected")
            changedTool=true
        } finally {
            runOnMainSync {
                game.dispatchKeyEvent(packet(KeyEvent.KEYCODE_D,KeyEvent.ACTION_UP))
                // This optional fresh-data scenario began in Mine mode.
                if(changedTool) tool?.let { control -> repeat(3) { control.performClick() } }
            }
            setInTouchMode(touchMode)
        }
    }

    private fun verifyHiddenFoldPaneRejectsFreshKeys() {
        val game=checkNotNull(resumed)
        val surface=descriptiveView("Vesperwake world")
        val pane=surface.parent as View
        val started=SystemClock.uptimeMillis()
        fun key(code:Int,action:Int)=KeyEvent(started,SystemClock.uptimeMillis(),action,code,0,0,
            KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_KEYBOARD)
        runOnMainSync {
            check(game.hasWindowFocus() && surface.isShown && pane.visibility==View.VISIBLE)
            try {
                // Same actual parent visibility set by FoldLayout when there is no safe pane.
                // Synthetic visibility, not a physical hinge/posture event.
                pane.visibility=View.INVISIBLE
                check(game.hasWindowFocus() && !surface.isShown)
                for(code in listOf(KeyEvent.KEYCODE_D,KeyEvent.KEYCODE_E)) {
                    check(!game.dispatchKeyEvent(key(code,KeyEvent.ACTION_DOWN))) { "Hidden field captured key $code" }
                    check(!game.dispatchKeyEvent(key(code,KeyEvent.ACTION_UP)))
                }
            } finally { pane.visibility=View.VISIBLE }
            check(surface.isShown && game.hasWindowFocus())
            check(game.dispatchKeyEvent(key(KeyEvent.KEYCODE_D,KeyEvent.ACTION_DOWN)))
            check(game.dispatchKeyEvent(key(KeyEvent.KEYCODE_D,KeyEvent.ACTION_UP)))
        }
        checkpoint("native-key-dispatch-ignores-hidden-play-pane-and-resumes-when-visible")
    }

    private fun verifyViewportClockWithModal() {
        val game=checkNotNull(resumed as? MainActivity)
        val view=java.util.concurrent.atomic.AtomicReference<ViewportClockProbe.Pulse>()
        val menu=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        ViewportClockProbe.attach(view)
        fun await(test:(ViewportClockProbe.Pulse)->Boolean):ViewportClockProbe.Pulse {
            repeat(60) {
                view.get()?.takeIf(test)?.let { return it }
                SystemClock.sleep(50L)
            }
            error("No matching viewport pulse: ${view.get()}")
        }
        try {
            MenuClockProbe.attach(menu)
            val visibleBefore=await { it.playable && !it.modal }
            await { it.playable && !it.modal && it.tick>visibleBefore.tick }
            runOnMainSync { game.viewportGateForDebug(false) }
            val hiddenWithoutMenu=await { !it.playable && !it.modal && it.revision>visibleBefore.revision }
            val afterHidden=await { !it.playable && !it.modal && it.number>=hiddenWithoutMenu.number+2 }
            check(afterHidden.revision==hiddenWithoutMenu.revision && afterHidden.tick==hiddenWithoutMenu.tick)
            runOnMainSync { game.viewportGateForDebug(true) }
            val firstVisible=await {
                it.playable && !it.modal && it.revision>hiddenWithoutMenu.revision && it.firstVisibleBefore>=0L
            }
            check(firstVisible.firstVisibleBefore==hiddenWithoutMenu.tick &&
                firstVisible.firstVisibleAfter==hiddenWithoutMenu.tick+1)
            touch("Info"); target("Field diagnostics")
            val opening=await { it.playable && it.modal }
            runOnMainSync { game.viewportGateForDebug(false) }
            val hidden=await { !it.playable && it.modal && it.revision>opening.revision }
            val later=await { !it.playable && it.modal && it.number>=hidden.number+2 }
            check(later.revision==hidden.revision && later.tick==hidden.tick && hidden.tick==opening.tick)
            runOnMainSync { game.viewportGateForDebug(true) }
            val stillPaused=await { it.playable && it.modal && it.revision>hidden.revision }
            check(stillPaused.tick==hidden.tick)
            dismissDialog("Field diagnostics","Jump")
            await { it.playable && !it.modal && it.tick>stillPaused.tick }
            val resumed=checkNotNull(menu.get())
            check(resumed.firstResumeBefore==stillPaused.tick && resumed.firstResumeAfter==stillPaused.tick+1)
            checkpoint("viewport-worker-frozen-on-hidden-pulses-and-open-modal-resumed-one-tick")
        } finally {
            runOnMainSync { game.viewportGateForDebug(true) }
            ViewportClockProbe.detach(view); MenuClockProbe.detach(menu)
        }
    }

    private fun verifyKeyLeaseAfterMenu() {
        runOnMainSync { verifyTouchRoomNativeProof() }
        launch(); button("Jump"); waitForStableDock()
        verifyHiddenFoldPaneRejectsFreshKeys()
        verifyViewportClockWithModal()
        runOnMainSync { verifyExternalRepeatEvents(checkNotNull(resumed)) }
        verifySpaceActivatesFocusedTool()
        val downAt=SystemClock.uptimeMillis()
        fun key(code:Int,action:Int,repeat:Int=0) {
            val e=KeyEvent(downAt,SystemClock.uptimeMillis(),action,code,repeat,0,
                KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_KEYBOARD)
            check(uiAutomation.injectInputEvent(e,true)) { "Native keyboard event was refused: $code/$action/$repeat" }
        }
        val move=KeyEvent.KEYCODE_D
        val aim=KeyEvent.KEYCODE_J
        val use=KeyEvent.KEYCODE_E
        try {
            key(move,KeyEvent.ACTION_DOWN); key(aim,KeyEvent.ACTION_DOWN)
            requireRendered("fresh key presses own movement and aim") {it[6]>0.0 && it[7]==1.0}
            touch("Info"); target("Field diagnostics")
            dismissDialog("Field diagnostics","Jump")
            val neutral=requireRendered("menu returned with released keys") {it[6]==0.0 && it[7]==0.0 && it[8]==0.0}
            // Let Android dispatch fresh keys normally; supply exact old repeat packets at the
            // Activity boundary so InputDispatcher cannot normalize the stored repeatCount.
            runOnMainSync {
                val game=checkNotNull(resumed)
                check(game.hasWindowFocus())
                for(code in intArrayOf(move,aim,use)) {
                    val old=KeyEvent(downAt,SystemClock.uptimeMillis(),KeyEvent.ACTION_DOWN,code,1,0,
                        KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_KEYBOARD)
                    check(game.dispatchKeyEvent(old))
                }
            }
            requireRendered("old repeats did not revive keyboard ownership") {
                it[4]>neutral[4]+2 && it[6]==0.0 && it[7]==0.0 && it[8]==0.0
            }
            key(move,KeyEvent.ACTION_UP); key(aim,KeyEvent.ACTION_UP); key(use,KeyEvent.ACTION_UP)
            key(aim,KeyEvent.ACTION_DOWN)
            requireRendered("fresh key still works after menu transition") {it[7]==1.0 && it[8]==0.0}
        } finally {
            key(move,KeyEvent.ACTION_UP); key(aim,KeyEvent.ACTION_UP); key(use,KeyEvent.ACTION_UP)
        }
        checkpoint("native-repeated-keys-did-not-revive-gameplay-after-menu")
    }

    private fun verifyMaterialInspection() {
        val proof=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        MenuClockProbe.attach(proof)
        try {
            launchFieldFixture(); button("Jump"); waitForStableDock()
            for(name in listOf("Earth","Moss","Stone","Lumen")) descriptiveView("$name, 0 available")
            touch("Craft"); target("Fieldwork")
            val limit=SystemClock.uptimeMillis()+5_000L
            while(proof.get()?.paused!=true && SystemClock.uptimeMillis()<limit) SystemClock.sleep(40L)
            val frozen=checkNotNull(proof.get())
            check(frozen.paused)
            fun remainsPaused(message:String) {
                val now=checkNotNull(proof.get())
                check(now.paused && now.tick==frozen.tick && now.modalRevision==frozen.modalRevision) {
                    "$message changed the modal clock: $now vs $frozen"
                }
            }
            dialogAction("Field Pack"); target("Survey stock")
            dialogAction("Inspect materials"); target("Material index")
            for(name in listOf("Earth","Moss","Stone","Lumen")) target("$name · 0 carried")
            dialogAction("Lumen · 0 carried")
            target("Material details"); target("0 carried")
            target("Inspecting does not select, reserve, or spend stock.")
            target("Kindle Lumen")
            target("Missing ingredients.")
            target("Uses 1 Lumen per craft.")
            target("Produces 2 Lumen per craft.")
            target("Net +1 Lumen.")
            target("One carried Lumen is required to start")
            check(find("Craft Kindle Lumen")==null && find("Equip from pack")==null)
            remainsPaused("Material details")
            dialogAction("Back to materials"); target("Material index")
            remainsPaused("Back to materials")
            dialogAction("Lumen · 0 carried"); target("Material details")
            fun related() {
                scrollDialogTo("Choose a recipe to track")
                dialogAction("Choose a recipe to track")
                val relatedWindow=target("Related recipes").windowId
                val initialConfirm=target("Track recipe")
                check(initialConfirm.windowId==relatedWindow && !initialConfirm.isEnabled)
                check(find("Press Stone")==null && find("Mossbound Pick")==null)
                // The ListView's checked text can accept an accessibility action
                // without selecting its host row. See the same tap a player uses.
                val row=target("Kindle Lumen")
                check(row.windowId==relatedWindow && row.packageName?.toString()==targetContext.packageName &&
                    row.text?.toString()=="Kindle Lumen" && row.isVisibleToUser && row.isEnabled)
                val bounds=Rect()
                row.getBoundsInScreen(bounds)
                check(!bounds.isEmpty)
                TouchSession { uiAutomation.injectInputEvent(it,true) }.use { input ->
                    input.down(17,bounds.exactCenterX(),bounds.exactCenterY()); input.up(17)
                }
                checkpoint("related-kindle-touch-delivered")
                val deadline=SystemClock.uptimeMillis()+5_000L
                var confirmReady=false
                while(!confirmReady && SystemClock.uptimeMillis()<deadline) {
                    val confirm=find("Track recipe")
                    // The standard AlertDialog style exposes its all-caps label to
                    // accessibility; match the whole label without enforcing case.
                    confirmReady=confirm?.windowId==relatedWindow &&
                        confirm.text?.toString().equals("Track recipe",ignoreCase=true) &&
                        confirm.isEnabled && confirm.isClickable
                    if(!confirmReady) SystemClock.sleep(40L)
                }
                if(!confirmReady) runCatching { capture("genesis-related-confirm-unavailable.png") }
                check(confirmReady) {
                    val last=find("Track recipe")
                    "Selecting Kindle Lumen never enabled Track recipe: text=${last?.text}, " +
                        "enabled=${last?.isEnabled}, clickable=${last?.isClickable}, window=${last?.windowId}/$relatedWindow"
                }
                remainsPaused("Unconfirmed related recipe")
            }
            related()
            dialogAction("Back to material")
            target("Material details"); target("0 carried")
            remainsPaused("Return to the same material")
            related()
            dialogAction("Track recipe"); target("Survey stock"); target("Tracking: Kindle Lumen")
            remainsPaused("Return to Field Pack")
            dialogAction("Open tracked recipe")
            target("Workshop"); target("Moss 0/1 · Stone 0/1 · Lumen 0/1")
            check(!scrollDialogTo("Craft Kindle Lumen").isEnabled)
            remainsPaused("Open the tracked formula without crafting")
            dialogAction("Field Pack"); target("Tracking: Kindle Lumen")
            scrollDialogTo("No materials carried")
            remainsPaused("Back from the tracked formula")
            dismissDialog("Field Pack","Jump")
            val deadline=SystemClock.uptimeMillis()+5_000L
            while(proof.get()?.let { !it.paused && it.modalRevision>frozen.modalRevision && it.firstResumeAfter>=0 }!=true &&
                SystemClock.uptimeMillis()<deadline) SystemClock.sleep(40L)
            val resumedClock=checkNotNull(proof.get())
            check(!resumedClock.paused && resumedClock.modalRevision>frozen.modalRevision &&
                resumedClock.firstResumeBefore==frozen.tick && resumedClock.firstResumeAfter==frozen.tick+1L)
            for(name in listOf("Earth","Moss","Stone","Lumen")) {
                val cell=descriptiveView("$name, 0 available")
                runOnMainSync { check(!cell.isSelected) }
            }
            requireRendered("material inspector left controls neutral"){it[6]==0.0 && it[7]==0.0 && it[8]==0.0}
            checkpoint("native-material-index-and-lumen-net-read-only-through-one-modal-revision")
        } finally { MenuClockProbe.detach(proof) }
    }

    private fun verifyRecipeTracking() {
        runOnMainSync { qualifyRecipeTrackingWrapping(targetContext) }
        val proof=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        MenuClockProbe.attach(proof)
        try {
            launch(); button("Jump"); waitForStableDock()
            touch("Craft"); target("Fieldwork")
            val limit=SystemClock.uptimeMillis()+5_000L
            while(proof.get()?.paused!=true && SystemClock.uptimeMillis()<limit) SystemClock.sleep(40L)
            val frozen=checkNotNull(proof.get())
            check(frozen.paused)
            fun stillFrozen() {
                val now=checkNotNull(proof.get())
                check(now.paused && now.tick==frozen.tick && now.modalRevision==frozen.modalRevision)
            }
            dialogAction("Field Pack"); target("No materials carried")
            dialogAction("Workshop"); target("Earth 0/2")
            fun openTrack(label:String) {
                dialogAction(label)
                target("Recipe tracking")
                check(!target("Apply tracking").isEnabled)
            }
            openTrack("Track recipe")
            dialogAction("Press Stone")
            dialogAction("Cancel"); target("Earth 0/2")
            openTrack("Track recipe")
            target("No tracked recipe · Current")
            dialogAction("Press Stone")
            dialogAction("Apply tracking")
            target("Tracking: Press Stone")
            target("Still needed: 2 earth.")
            target("No materials carried")
            stillFrozen()
            dialogAction("Workshop"); target("Earth 0/2")
            openTrack("Change tracked recipe")
            target("Press Stone · Current")
            dialogAction("No tracked recipe")
            dialogAction("Apply tracking")
            target("No materials carried")
            check(find("Tracking: Press Stone")==null)
            stillFrozen()
            dismissDialog("Field Pack","Jump")
            descriptiveView("Earth, 0 available")
            descriptiveView("Stone, 0 available")
            checkpoint("native-recipe-tracker-choose-cancel-clear-without-craft")
        } finally { MenuClockProbe.detach(proof) }
    }

    private fun verifyPackQuietAndThumbs() {
        val proof=java.util.concurrent.atomic.AtomicReference<MenuClockObservation>()
        MenuClockProbe.attach(proof)
        try {
            launch(); button("Jump"); waitForStableDock()
            fun waitClock(why:String,match:(MenuClockObservation)->Boolean):MenuClockObservation {
                repeat(80) {
                    proof.get()?.let { if(match(it)) return it }
                    SystemClock.sleep(60)
                }
                error("No worker clock witness for $why; last=${proof.get()}")
            }
            val initial=waitClock("active shoreline") {!it.paused && it.tick>=6}
            touch("Craft"); target("Fieldwork")
            val frozen=waitClock("native Craft took modal ownership") {
                it.paused && it.modalRevision>initial.modalRevision
            }
            fun sameFreeze(why:String) {
                repeat(12) {
                    val now=proof.get()
                    check(now?.paused==true && now.tick==frozen.tick &&
                        now.modalRevision==frozen.modalRevision) { "$why changed the frozen world: $now vs $frozen" }
                    SystemClock.sleep(100)
                }
            }
            dialogAction("Field Pack"); target("Survey stock"); target("Tool roll")
            sameFreeze("Field Pack")
            dialogAction("Workshop"); target("Workshop"); target("Earth 0/2")
            check(!target("Craft Press Stone").isEnabled)
            sameFreeze("nested Workshop")
            dialogAction("Field Pack"); target("Survey stock")
            sameFreeze("return to Field Pack")
            checkpoint("quiet-field-pack-workshop-held-one-modal-revision")
            dismissDialog("Field Pack","Jump")
            val first=waitClock("first simulation tick after Field Pack") {
                !it.paused && it.modalRevision>frozen.modalRevision && it.firstResumeAfter>=0L
            }
            check(first.firstResumeBefore==frozen.tick && first.firstResumeAfter==frozen.tick+1) {
                "Field Pack released a simulation backlog: $first"
            }
            fun neutral(s:DoubleArray)=s[4]>frozen.tick && s[6]==0.0 && s[7]==0.0 && s[8]==0.0
            requireRendered("Field Pack released neutral controls and fresh Canvas",::neutral)
            dualThumbWalk()
            requireRendered("double thumbs released after Quiet Field Pack",::neutral)
            checkpoint("quiet-field-pack-resumed-once-and-native-dual-thumbs-worked")
        } finally { MenuClockProbe.detach(proof) }
    }

    private fun craftEditJournal(bytes:ByteArray,expectedCount:Int):List<Triple<Int,Int,Int>> {
        val b=java.nio.ByteBuffer.wrap(bytes)
        check(b.int==0x56535052 && b.int==3) { "Expected an explicit version-3 test fixture" }
        b.position(57)
        val n=b.int
        check(n==expectedCount && bytes.size==74+n*9) { "Unexpected terrain edit count $n" }
        return List(n) { Triple(b.int,b.int,b.get().toInt()) }
    }

    private fun verifyEarnedCraft(batch:Int=1,evidence:java.util.concurrent.atomic.AtomicReference<MenuClockObservation>?=null) {
        check(batch==1 || batch==2)
        val cost=2*batch
        val slot=com.shamelessabyss.vesperwake.core.WorldSlot.TWO
        val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE)
        check(!prefs.contains("active") &&
            targetContext.filesDir.list()?.none { it.startsWith(slot.basename) }==true) {
            "Requires fresh disposable APK data and an empty World 2"
        }
        val stage=Sandbox.begin(8L)
        val moss=com.shamelessabyss.vesperwake.core.Tile.MOSS
        val earth=com.shamelessabyss.vesperwake.core.Tile.EARTH
        val stone=com.shamelessabyss.vesperwake.core.Tile.STONE
        val lumen=com.shamelessabyss.vesperwake.core.Tile.LUMEN
        repeat(20) { stage.tick() }
        fun earn(y:Int,material:com.shamelessabyss.vesperwake.core.Tile) {
            val ray=com.shamelessabyss.vesperwake.core.ToolRay
            val cell=com.shamelessabyss.vesperwake.core.ToolRay.Cell(0,y)
            val required=stage.requiredMiningTicks(material)
            check(required>0 && stage.tile(0,y)==material)
            repeat(required) { step ->
                check(ray.trace(stage.x,stage.y,0.0,1.0,1.0,stage::tile).mine==cell)
                val expected=if(step+1==required) com.shamelessabyss.vesperwake.core.MineResult.MINED
                    else com.shamelessabyss.vesperwake.core.MineResult.WORKING
                check(stage.workMine(0,y)==expected)
                stage.tick()
            }
            repeat(20) { stage.tick() }
        }
        earn(10,moss)
        for(y in 11..(10+cost)) earn(y,earth)
        fun has(w:Sandbox,e:Int,s:Int)=w.seed==8L && w.count(earth)==e && w.count(stone)==s &&
            w.count(moss)==1 && w.count(lumen)==0 && !w.ownsMossboundPick
        check(has(stage,cost,0))
        val before=stage.encode()
        val edits=craftEditJournal(before,cost+1)
        check(edits==(10..(10+cost)).map { Triple(0,it,com.shamelessabyss.vesperwake.core.Tile.AIR.ordinal) })
        val file=File(targetContext.filesDir,slot.basename)
        java.nio.channels.FileChannel.open(file.toPath(),java.nio.file.StandardOpenOption.CREATE_NEW,
            java.nio.file.StandardOpenOption.WRITE).use { channel ->
            val bytes=java.nio.ByteBuffer.wrap(before)
            while(bytes.hasRemaining()) check(channel.write(bytes)>0)
            channel.force(true)
        }
        check(decoded(slot.basename)?.world?.let { has(it,cost,0) }==true)
        check(prefs.edit().putString("active",slot.name).commit())
        checkpoint(if(batch==1) "field-craft-ingredients-earned-by-three-aimed-core-extractions"
            else "field-batch-ingredients-earned-by-five-aimed-core-extractions")
        fun counts(e:Int,s:Int) {
            descriptiveView("Earth, $e available"); descriptiveView("Stone, $s available")
            descriptiveView("Moss, 1 available"); descriptiveView("Lumen, 0 available")
        }
        fun workshop() {
            waitForStableDock(); touch("Craft"); target("Fieldwork"); dialogAction("Field Pack")
            target("Survey stock"); dialogAction("Workshop"); target("Workshop")
        }
        launchFieldFixture(); button("Jump"); counts(cost,0); workshop()
        val ready=target("Earth $cost/2").text.toString()
        check(ready.contains("Produces: 1 Stone") && ready.contains("Ready to craft"))
        if(batch==2) {
            val max=target("Set max: Press Stone")
            val spot=Rect(); max.getBoundsInScreen(spot)
            check(max.isVisibleToUser && max.isEnabled && !spot.isEmpty)
            pointTap(PointF(spot.exactCenterX(),spot.exactCenterY()))
            val quote=target("Quantity 2 of 2").text.toString()
            check(quote.contains("Uses: 4 Earth") && quote.contains("Produces: 2 Stone"))
            target("Earth 4/2") // changing the preview still hasn't spent any Earth
            if(evidence!=null) capturePausedModal("genesis-batch-before-use-qualified.png",evidence,
                "Workshop","Quantity 2 of 2","Uses: 4 Earth","Produces: 2 Stone","Craft Press Stone ×2")
        }
        val commit=target(if(batch==1) "Craft Press Stone" else "Craft Press Stone ×2")
        check(commit.isVisibleToUser && commit.isEnabled && commit.isClickable)
        val rect=Rect(); commit.getBoundsInScreen(rect); check(!rect.isEmpty)
        pointTap(PointF(rect.exactCenterX(),rect.exactCenterY()))
        button("Jump"); counts(0,batch)
        checkpoint(if(batch==1) "native-workshop-pressed-stone-and-live-counts-changed"
            else "native-workshop-pressed-two-stone-and-live-counts-changed")
        workshop()
        val receipt=target("Last craft: Press Stone").text.toString()
        check(receipt=="Last craft: Press Stone\nSpent $cost Earth\nMade $batch Stone")
        val unavailable=scrollDialogTo("Earth 0/2").text.toString()
        check(unavailable.contains("Missing 2 Earth") && !scrollDialogTo("Craft Press Stone").isEnabled)
        capture(if(batch==1)"genesis-earned-craft.png" else "genesis-earned-batch.png")
        dismissDialog("Workshop","Jump")
        runOnMainSync { check(checkNotNull(resumed).moveTaskToBack(true)) }
        val after=awaitSlot(slot.basename,"crafted World 2 save") { has(it,0,batch) && it.clockTicks>stage.clockTicks }
        check(after.world.x==stage.x && craftEditJournal(after.bytes,cost+1)==edits)
        launchFieldFixture(); button("Jump"); counts(0,batch)
        checkpoint("native-craft-restored-exact-ingredients-output-and-terrain-journal")
    }

    override fun onStart() {
        val result=Bundle()
        val owner=targetContext.applicationContext as Application
        owner.registerActivityLifecycleCallbacks(observer)
        try {
            if(scenario=="moonriseMenu") {
                var passed=false
                runOnMainSync {
                    // Exercise both the packaged artwork and a failed decoder with the same menu.
                    for (missing in listOf(false,true)) {
                        val menu=if(missing) MoonriseMenu(targetContext,null) else MoonriseMenu(targetContext)
                        val button=android.widget.Button(targetContext).apply { text="Continue" }
                        menu.addView(button)
                        for ((w,h) in listOf(540 to 1200,1041 to 851)) {
                            fun exact(px:Int)=View.MeasureSpec.makeMeasureSpec(px,View.MeasureSpec.EXACTLY)
                            menu.measure(exact(w),exact(h))
                            menu.layout(0,0,w,h)
                            check(button.width>0 && button.height>0)
                            val bmp=android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888)
                            try {
                                menu.draw(android.graphics.Canvas(bmp))
                                check(bmp.getPixel(w*78/100,h*30/100)!=bmp.getPixel(w-1,h-1))
                            } finally { bmp.recycle() }
                        }
                    }
                    passed=true
                }
                check(passed)
                result.putString("stream","\nMOONRISE_MENU_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="riverNoWindow") {
                check(targetContext.packageName=="com.shamelessabyss.vesperwake.qa.river")
                // No activities, slot access, game UI, swapchains or screenshots.
                // Match the actual close order on WorldLane and the main looper.
                repeat(16) { i->
                    val done=java.util.concurrent.CountDownLatch(1)
                    runOnMainSync {
                        val runtime=EidolithNativeRuntime()
                        check(runtime.start())
                        runtime.close()
                        WorldLane.worker.execute {
                            android.os.Handler(android.os.Looper.getMainLooper()).post {done.countDown()}
                        }
                    }
                    check(done.await(4,java.util.concurrent.TimeUnit.SECONDS))
                    SystemClock.sleep(280)
                    checkpoint("empty-cycle-$i-native-"+android.os.Debug.getNativeHeapAllocatedSize())
                }
                result.putString("stream","\nRIVER_EMPTY_PASS\n")
                finish(Activity.RESULT_OK,result);return
            }
            val pool=scenario=="basin" || scenario=="basinCold"
            val overdrive=pool || scenario=="cosmo" || scenario=="cosmoCold"
            if(overdrive || scenario=="watershed" || scenario=="watershedCold" || scenario=="reedBanks" || scenario=="reedCold") {
                if(scenario!="watershedCold" && scenario!="reedCold" && scenario!="cosmoCold" && scenario!="basinCold") createRiverSiblings(0L,true,scenario=="reedBanks",overdrive,pool)
                else {
                    val slot=riverSlots()[1]
                    val bytes=File(targetContext.filesDir,slot.basename).readBytes()
                    val b=java.nio.ByteBuffer.wrap(bytes)
                    val reedCold=scenario=="reedCold"
                    if(pool) checkPool(b) else if(overdrive) checkOverdriveSave(b)
                    check(b.getShort(6).toInt()==(if(overdrive)4 else 3) && b.getLong(24)==(if(pool)22001L else if(reedCold)9L else 918812830L))
                    if(reedCold) {
                        val (x,y)=File(targetContext.filesDir,"switch-watershed-1-cut.txt").readText().split(" ").map { it.toInt() }
                        checkCut(b,x to y)
                    }
                    check(targetContext.getSharedPreferences("vesper_worlds_v1",Context.MODE_PRIVATE).getString("active",null)==slot.name)
                    launch()
                    waitForVulkanInputWitness()
                    waitForStableDock()
                    waitForVulkanInputWitness()
                    capture("switch-watershed-to-cold.png")
                    dualThumbWalk()
                    capture("switch-watershed-after-cold.png")
                }
                result.putString("stream","\nWATERSHED_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario.startsWith("nightAscend-") || scenario.startsWith("nightReopen-")) {
                val cold=scenario.startsWith("nightReopen-")
                if(cold) { launch(); waitForVulkanInputWitness() }
                else startAtTitle("Honey Saint",1963716225L)
                val walk=NightWalk(this,resumed as MainActivity,descriptiveView("Vesperwake world"),
                    rot=scenario.endsWith("-rot"))
                if(cold) walk.verifyReopened() else walk.run()
                var report=""
                runOnMainSync { report=(resumed as MainActivity).buildEidolithDiagnosticsJson() }
                check(org.json.JSONObject(report).getBoolean("scene_atlas_uploaded"))
                File(targetContext.filesDir,"journey/$scenario.json").writeText(report)
                result.putString("stream","\nNIGHT_ROUTE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario in setOf("nightReliquary","nightReliquaryReturn","nightNightjar","nightNightjarReturn",
                    "nightKilnwing","nightKilnwingReturn")) {
                val cold=scenario.endsWith("Return")
                val kilnwing=scenario.startsWith("nightKilnwing")
                val nightjar=scenario.startsWith("nightNightjar")
                val route=NightFlight(this,nightjar || kilnwing,kilnwing)
                val native=route.prepare(cold)
                launchFieldFixture()
                waitForStableDock()
                val field=descriptiveView("Vesperwake world")
                route.run(field,inputFloor(),descriptiveView("Jump") as Button,cold) {
                    touch("Pause")
                    target("Resume expedition")
                    val action=checkNotNull(find("Save",exact=true))
                    val bounds=Rect()
                    action.getBoundsInScreen(bounds)
                    check(action.isVisibleToUser && action.isEnabled && !bounds.isEmpty)
                    pointTap(PointF(bounds.exactCenterX(),bounds.exactCenterY()))
                    target("Saved and verified.")
                }
                var report=""
                runOnMainSync { report=(resumed as MainActivity).buildEidolithDiagnosticsJson() }
                val backend=org.json.JSONObject(report).getJSONObject("renderer_backend").getJSONObject("lumen")
                check(backend.getBoolean("proven_direct_vulkan") && backend.getLong("dropped_critical_quads")==0L)
                File(targetContext.filesDir,"journey/$scenario.json").writeText(report)
                val receipt=if(kilnwing) {
                    val code=if(cold)"KILNWING_RETURN_PASS" else "KILNWING_FLIGHT_PASS"
                    "$code seed=21 ledge=38,-6 lumen=0 stone=0 slots_one_two_unchanged=1"
                } else if(nightjar) {
                    val code=if(cold)"NIGHTJAR_RETURN_PASS" else "NIGHTJAR_FLIGHT_PASS"
                    "$code seed=21 glide=1 landing=1 slot_one_unchanged=1"
                } else {
                    val code=if(cold)"NIGHT_RELIQUARY_RETURN_PASS" else "NIGHT_RELIQUARY_PASS"
                    "$code seed=142 landing=302,6 lumen=4"
                }
                result.putString("stream","\n$native\n$receipt\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="nightHollowSun" || scenario=="nightBow" || scenario=="nightWhalefall" || scenario=="nightSiltbell" || scenario=="nightLacewing" || scenario=="nightUndertow" || scenario=="nightChorusglass" || scenario=="nightUnderstory") {
                val bow=scenario=="nightBow"
                val whale=scenario=="nightWhalefall"
                val pan=scenario=="nightSiltbell"
                val wing=scenario=="nightLacewing"
                val undertow=scenario=="nightUndertow"
                val choir=scenario=="nightChorusglass"
                val garden=scenario=="nightUnderstory"
                val stage=AfterBells(this,bow,whale,pan,wing,undertow,choir,garden)
                val native=stage.prepare()
                launchFieldFixture()
                waitForStableDock()
                val activity=resumed as MainActivity
                val field=descriptiveView("Vesperwake world")
                val proof=if(undertow) UndertowField(this,activity,field).observe(button("Jump"))
                    else if(garden) NightWalk(this,activity,field,false).observeUnderstory(::descriptiveView)
                    else NightWalk(this,activity,field,false).observeField(bow,whale,pan,wing,choir)
                var report=""
                runOnMainSync { report=activity.buildEidolithDiagnosticsJson() }
                val backend=org.json.JSONObject(report).getJSONObject("renderer_backend").getJSONObject("lumen")
                check(backend.getBoolean("proven_direct_vulkan") && backend.getLong("dropped_critical_quads")==0L)
                File(targetContext.filesDir,"journey/$scenario.json").writeText(report)
                stage.checkSiblings()
                val view=if(wing && BuildConfig.MYCELITH) {
                    val visit=NightWalk(this,activity,field,false).observeSightline()
                    runOnMainSync { report=activity.buildEidolithDiagnosticsJson() }
                    val live=org.json.JSONObject(report).getJSONObject("renderer_backend").getJSONObject("lumen")
                    check(live.getBoolean("proven_direct_vulkan") && live.getLong("dropped_critical_quads")==0L)
                    stage.checkSiblings()
                    "$visit\n"
                } else ""
                result.putString("stream","\n$native\n$proof siblings=unchanged\n$view")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="nightBells" || scenario=="nightBellReturn") {
                val cold=scenario=="nightBellReturn"
                if(cold) { launch(); waitForVulkanInputWitness() }
                else startAtTitle("Wind Bells",142L)
                waitForStableDock()
                NightBelfry(this,resumed as MainActivity,descriptiveView("Vesperwake world"),inputFloor()).run(reopened=cold)
                var report=""
                runOnMainSync { report=(resumed as MainActivity).buildEidolithDiagnosticsJson() }
                check(org.json.JSONObject(report).getBoolean("scene_atlas_uploaded"))
                File(targetContext.filesDir,"journey/$scenario.json").writeText(report)
                result.putString("stream","\nNIGHT_BELLS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario.startsWith("nightCoast-") || scenario.startsWith("nightCoastReturn-")) {
                val cold=scenario.startsWith("nightCoastReturn-")
                val (label,seed)=when(scenario.substringAfter('-')) {
                    "aurora" -> "Auroral Net" to 122L
                    "salvage" -> "Dreadtide Salvage" to 117L
                    else -> error("Unknown coast")
                }
                if(cold) { launch(); waitForVulkanInputWitness() }
                else startAtTitle(label,seed)
                waitForStableDock()
                NightCoast(this,descriptiveView("Vesperwake world"),inputFloor(),seed).run(reopened=cold)
                var report=""
                runOnMainSync { report=(resumed as MainActivity).buildEidolithDiagnosticsJson() }
                check(org.json.JSONObject(report).getBoolean("scene_atlas_uploaded"))
                File(targetContext.filesDir,"journey/$scenario.json").writeText(report)
                result.putString("stream","\nNIGHT_COAST_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="nightBankwatch") {
                val stage=AfterBells(this,false,bankwatch=true)
                val native=stage.prepare()
                launchFieldFixture()
                waitForStableDock()
                val activity=resumed as MainActivity
                NightFishing(this,descriptiveView("Vesperwake world"),inputFloor()).watchBank()
                var report=""
                runOnMainSync { report=activity.buildEidolithDiagnosticsJson() }
                val backend=org.json.JSONObject(report).getJSONObject("renderer_backend").getJSONObject("lumen")
                check(backend.getBoolean("proven_direct_vulkan") && backend.getLong("dropped_critical_quads")==0L)
                File(targetContext.filesDir,"journey/$scenario.json").writeText(report)
                stage.checkSiblings()
                result.putString("stream","\n$native\nBANKWATCH_TOUCH_PASS seed=54 bank=46 home=42 flag=1 moss=1,0 lumen=0,1 siblings=unchanged\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="nightFishing" || scenario=="nightFishReopen") {
                val cold=scenario=="nightFishReopen"
                if(cold) { launch(); waitForVulkanInputWitness() }
                else startAtTitle("Lantern Supper",12L)
                waitForStableDock()
                NightFishing(this,descriptiveView("Vesperwake world"),inputFloor()).run(reopened=cold)
                var report=""
                runOnMainSync { report=(resumed as MainActivity).buildEidolithDiagnosticsJson() }
                check(org.json.JSONObject(report).getBoolean("scene_atlas_uploaded"))
                File(targetContext.filesDir,"journey/$scenario.json").writeText(report)
                result.putString("stream","\nNIGHT_FISH_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="nightThumbs") {
                runOnMainSync { GripChecks.verify() }
                NightEquipmentChecks.verify()
                NightPackChecks.verify()
                VaultSignChecks.verify()
                DrystoneChecks.verify()
                VaultMasonryChecks.verify()
                SeedkinChecks.verify()
                VistaPolicyChecks.verify()
                SurfaceAtmosphereChecks.verify()
                BuildPatternChecks.verify()
                BuildWindowChecks.verify()
                MarketDeskChecks.verify()
                FieldRibbonChecks.verify()
                FieldNoticesChecks.verify()
                HotbarChecks.verify()
                AureliaHudChecks.verify()
                runOnMainSync { HotbarViewChecks.verify(targetContext) }
                ArchitectJourney.verify(this)
                runOnMainSync { BuildCanvasChecks.verify(targetContext) }
                var arrived:ByteArray?=null
                val houseReport=ForgeJourney.verify(this) { check(arrived==null);arrived=it }
                OwlJourney.verify(this)
                val orchardReport=IrrigationJourney.verify(this)
                SeedkinJourney.verify(this)
                val grazerReport=GrazerCrossingChecks.verify(this)
                PathlightJourney.verify(this)
                RainwardFlightJourney.verify(this)
                val siteReport=WatersignJourney.verify(this)
                verifyKilnJourney()
                verifyDrystoneJourney()
                nightThumbs()
                val touchReport=freeholdTouch(checkNotNull(arrived))
                result.putString("stream","\n$houseReport\n$siteReport\n$orchardReport\n$touchReport\n$grazerReport\nRAINWARD_FLIGHT_JNI_PASS seeds=50,-58\nROOT_BANK_JNI_PASS seed=541\nKINROOT_JNI_PASS seed=50 guide=170,7 cycle=2280,1520 cold=1\nAION_GROVE_JNI_PASS seed=541 boards=11\nCONVERGENCE_JNI_PASS seed=541 masks=64,192 paid=3\nNIGHT_THUMBS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="riverLodge") {
                createRiverSiblings(2047400137L,overdrive=true)
                result.putString("stream","\nRIVER_CREATE_PASS\n")
                finish(Activity.RESULT_OK,result)
                return
            }
            if(scenario=="riverCreate" || scenario=="riverOutpost") {
                createRiverSiblings(if(scenario=="riverOutpost") -71432969L else 40101L)
                result.putString("stream","\nRIVER_CREATE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="riverSlots" || scenario=="riverSoak" || scenario=="riverControl" || scenario=="riverReference" || scenario=="riverCabin" || scenario=="riverBack") {
                val storage=targetContext.getSharedPreferences("vesper_worlds_v1", Context.MODE_PRIVATE)
                val slots=riverSlots()
                fun current()=storage.getString("active",null)
                fun saved(n:Int)=File(targetContext.filesDir,slots[n].basename).readBytes()
                check(current()==(if(scenario=="riverBack") "TWO" else "ONE"))
                val a=saved(1)
                val b=saved(2)
                val c=saved(3)
                check(a.take(4)==b.take(4) && a.take(4)=="VPC1".toByteArray().toList())
                check(a.slice(8..23)!=b.slice(8..23) && a.slice(24..32)==b.slice(24..32))
                check(c.take(4)=="VSPR".toByteArray().toList() && c.slice(8..15)==a.slice(24..31))
                launch()
                var origin=if(scenario=="riverBack") 2 else 1
                val order=when(scenario) {
                    "riverCabin" -> listOf(2)
                    "riverBack" -> listOf(1)
                    "riverSoak", "riverControl" -> List(3){listOf(2,3,1,2,1)}.flatten()
                    else -> listOf(2,3,1,2,1)
                }
                val prior=ArrayList<java.lang.ref.WeakReference<Activity>>()
                val initialRetired=retiredFields.get()
                val control=scenario=="riverControl"
                val reference=scenario=="riverReference"
                val samples=File(targetContext.filesDir,if(reference)"switch-reference.tsv" else "switch-control.tsv")
                fun memoryPoint(stage:String,index:Int) {
                    val mem=android.os.Debug.MemoryInfo()
                    android.os.Debug.getMemoryInfo(mem)
                    val runtime=Runtime.getRuntime()
                    val managed=runtime.totalMemory()-runtime.freeMemory()
                    val native=android.os.Debug.getNativeHeapAllocatedSize()
                    val retired=retiredFields.get()-initialRetired
                    val threads=Thread.getAllStackTraces().size
                    val stats=mem.memoryStats
                    val graphics=stats["summary.graphics"]?.toIntOrNull() ?: -1
                    val fds=File("/proc/self/fd").list()?.size ?: -1
                    val rss=File("/proc/self/status").useLines { lines ->
                        lines.firstOrNull { it.startsWith("VmRSS:") }?.substringAfter(':')?.trim()?.substringBefore(' ')?.toLongOrNull()
                    } ?: -1L
                    val activity=System.identityHashCode(resumed)
                    val slot=current()
                    samples.appendText("$stage\t$index\t${SystemClock.elapsedRealtime()}\t${mem.totalPss}\t${mem.totalPrivateDirty}\t$native\t$managed\t$threads\t$retired\t$graphics\t$fds\t$rss\t$activity\t$slot\n")
                }
                if(control||reference) {
                    samples.writeText("stage\tindex\tms\tpss_kib\tprivate_dirty_kib\tnative_bytes\tmanaged_bytes\tjava_threads\tdestroyed\tgraphics_kib\tfds\trss_kib\tactivity\tslot\n")
                    waitForVulkanInputWitness()
                    memoryPoint("start",0)
                }
                // Independent cold processes keep the two controls out of
                // the switch run. No reference to its first Activity survives.
                if(reference) {
                    val first=checkNotNull(resumed)
                    for(phase in listOf("idle","captures")) for(ix in 0 until 15) {
                        SystemClock.sleep(1000)
                        waitForVulkanInputWitness()
                        check(resumed===first && current()==slots[1].name)
                        if(phase=="captures") {
                            // Same screen grabs and PixelCopy workload as a normal switch.
                            capture("switch-control-$ix-still.png")
                            capture("switch-control-$ix-to-still.png")
                        }
                        memoryPoint(phase,ix)
                    }
                    check(samples.readLines().size==32)
                    // Separate dialog windows and SurfaceView reattachment
                    // from replacing the whole Activity. Same slot, same GPU
                    // owner. No screenshots, direct save changes or second game.
                    fun findSurface(v:View):android.view.SurfaceView? {
                        if(v is android.view.SurfaceView) return v
                        if(v is android.view.ViewGroup) for(i in 0 until v.childCount) {
                            val found=findSurface(v.getChildAt(i))
                            if(found!=null) return found
                        }
                        return null
                    }
                    repeat(6) { ix ->
                        waitForVulkanInputWitness()
                        val field=descriptiveView("Vesperwake world")
                        val pos=Rect()
                        runOnMainSync {check(field.getGlobalVisibleRect(pos))}
                        pointTap(PointF(pos.right-28f,pos.top+28f))
                        target("Resume expedition")
                        dialogAction("Worlds")
                        target("World 1 ·")
                        dialogAction("Close")
                        waitForVulkanInputWitness()
                        SystemClock.sleep(750)
                        check(resumed===first && current()==slots[1].name)
                        memoryPoint("menus",ix)
                    }
                    repeat(6) { ix ->
                        runOnMainSync { checkNotNull(findSurface(first.window.decorView)).visibility=View.GONE }
                        SystemClock.sleep(400)
                        runOnMainSync { checkNotNull(findSurface(first.window.decorView)).visibility=View.VISIBLE }
                        SystemClock.sleep(1000)
                        waitForVulkanInputWitness()
                        check(resumed===first && current()==slots[1].name)
                        memoryPoint("surface",ix)
                    }
                    check(samples.readLines().size==44)
                    result.putString("stream","\nRIVER_REFERENCE_PASS\n")
                    finish(Activity.RESULT_OK,result)
                    return
                }
                for((ix,n) in order.withIndex()) {
                    val before=checkNotNull(resumed)
                    prior.add(java.lang.ref.WeakReference(before))
                    val untouched=(1..3).filter{it!=origin && it!=n}.associateWith(::saved)
                    waitForVulkanInputWitness()
                    val screen=descriptiveView("Vesperwake world")
                    val rect=Rect()
                    runOnMainSync { check(screen.getGlobalVisibleRect(rect)) }
                    pointTap(PointF(rect.right-28f,rect.top+28f))
                    target("Resume expedition")
                    dialogAction("Worlds")
                    val here=target("World "+origin+" ·")
                    check(here.text.contains("active"))
                    // The live library sizes its action footer and rows on first
                    // layout. Resolve the target after the window settles so a
                    // pre-layout rectangle cannot tap the neighbouring save.
                    SystemClock.sleep(250)
                    val item=target("World "+n+" ·")
                    val title=item.text.toString()
                    check(title.contains("40101") && title.contains("Continental")== (n!=3))
                    val box=Rect()
                    item.getBoundsInScreen(box)
                    if(!control) capture("switch-$ix-list.png")
                    pointTap(PointF(box.exactCenterX(),box.exactCenterY()))
                    val end=SystemClock.uptimeMillis()+20000
                    while(SystemClock.uptimeMillis()<end && (resumed==null || resumed===before || current()!=slots[n].name)) SystemClock.sleep(50)
                    check(resumed!=null && resumed!==before && current()==slots[n].name)
                    waitForVulkanInputWitness()
                    SystemClock.sleep(1000)
                    for((slot,bytes) in untouched)check(bytes.contentEquals(saved(slot)))
                    if(control) memoryPoint("switch-no-capture",ix) else capture("switch-$ix-to-$n.png")
                    var reported=""
                    runOnMainSync { reported=(checkNotNull(resumed) as MainActivity).buildEidolithDiagnosticsJson() }
                    val file=if(control)"switch-control-$ix.json" else "switch-$ix-to-$n.json"
                    File(targetContext.filesDir,file).writeText(reported)
                    val doc=org.json.JSONObject(reported)
                    check(doc.getBoolean("scene_atlas_uploaded"))
                    check(doc.getJSONObject("renderer_backend").getJSONObject("lumen").getBoolean("proven_direct_vulkan"))
                    checkpoint("river: $origin -> $n, $title, Vulkan ready")
                    origin=n
                }
                if(scenario=="riverSoak" || control) {
                    val deadline=SystemClock.uptimeMillis()+12000
                    while(retiredFields.get()-initialRetired<prior.size && SystemClock.uptimeMillis()<deadline) {
                        SystemClock.sleep(100)
                    }
                    fun record(stage:String) {
                        val mem=android.os.Debug.MemoryInfo()
                        android.os.Debug.getMemoryInfo(mem)
                        checkpoint("retirement $stage requested=${prior.size} destroyed=${retiredFields.get()-initialRetired}"+
                            " referenced=${prior.count { it.get()!=null }} pss_kib=${mem.totalPss}"+
                            " native_bytes=${android.os.Debug.getNativeHeapAllocatedSize()}")
                    }
                    record("live")
                    // Only the test driver requests collection, after all normal-play
                    // measurements. Collection timing is advisory, never a pass gate.
                    repeat(2) {
                        System.gc()
                        System.runFinalization()
                        SystemClock.sleep(1200)
                    }
                    record("settled")
                    if(control){
                        repeat(6) { i -> SystemClock.sleep(1000);memoryPoint("settled",i) }
                        check(samples.readLines().size==23)
                    }
                    check(retiredFields.get()-initialRetired>=prior.size) { "Outgoing Activity did not retire" }
                }
                result.putString("stream","\nRIVER_SWITCH_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="waterJourney") {
                launch()
                waitForVulkanInputWitness()
                if(journeyArgs.getString("from") in setOf("fenwalk","fenreturn")) {
                    waitForStableDock()
                    waitForVulkanInputWitness()
                }
                WaterJourney(this,descriptiveView("Vesperwake world"),
                    inputFloor(),journeyArgs).run()
                var reported=""
                runOnMainSync { reported=(checkNotNull(resumed) as MainActivity).buildEidolithDiagnosticsJson() }
                check(org.json.JSONObject(reported).getBoolean("scene_atlas_uploaded"))
                File(targetContext.filesDir,"journey/backend.json").writeText(reported)
                result.putString("stream","\nWATER_JOURNEY_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="prisma") {
                runOnMainSync { qualifyReportedControllerAxes(targetContext) }
                checkpoint("prisma-reported-axis-adapter-bounds-neutral-and-disconnect")
                verifyPrismaRuntime()
                result.putString("stream","\nPRISMA_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="prismaSwitchback") {
                checkpoint("prisma-switchback-instrumentation-started")
                check(ControlStore(targetContext).read()==com.shamelessabyss.vesperwake.core.ControlProfile()) {
                    "Prisma Switchback requires untouched disposable control preferences"
                }
                ControlStore(targetContext).write(com.shamelessabyss.vesperwake.core.ControlProfile(autoMine=true,stickJump=false))
                verifySwitchbackWorld(prisma=true)
                result.putString("stream","\nPRISMA_SWITCHBACK_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            // Preserve the old aim-only/manual-button gate explicitly. New defaults
            // are exercised separately by the Prisma scenario, not silently disabled.
            if(scenario !in setOf("optionalInput","weatherMotionPreference")) {
                ControlStore(targetContext).write(com.shamelessabyss.vesperwake.core.ControlProfile(autoMine=false,stickJump=false))
            }
            if(scenario=="controlsVisibilityPreset") {
                launch(); button("Jump")
                runOnMainSync { verifyControlsVisibilityPreset(checkNotNull(resumed)) }
                result.putString("stream","\nCONTROLS_VISIBILITY_PRESET_NATIVE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="surveySealPanel") {
                runOnMainSync { verifySurveySealPanel(targetContext) }
                result.putString("stream","\nSURVEY_SEAL_PANEL_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="fieldActorsCanvas") {
                runOnMainSync {
                    verifyGlassbackPainter()
                    verifySurveyorGearPainter()
                    verifyMiningChipPainter()
                    verifyPrismaAtlasPainting(targetContext.assets)
                }
                result.putString("stream","\nFIELD_ACTORS_CANVAS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="surveyorStrideCanvas") {
                runOnMainSync { verifySurveyorStride() }
                result.putString("stream","\nSURVEYOR_STRIDE_CANVAS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="mosskipperCanvas") {
                runOnMainSync { verifyMosskipperPainter() }
                result.putString("stream","\nMOSSKIPPER_CANVAS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="steppeVisual") {
                qualifySteppePixels()
                result.putString("stream","\nSTEPPE_TUFT_PIXEL_PROOF_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="glassbackOpen" || scenario=="glassbackCover") {
                val covered=scenario=="glassbackCover"
                verifyGlassbackCover(covered)
                val marker=if(covered) "GLASSBACK_COVER_NATIVE_SMOKE_PASS" else "GLASSBACK_OPEN_NATIVE_SMOKE_PASS"
                result.putString("stream","\n$marker\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="switchbackWorld") {
                verifySwitchbackWorld()
                result.putString("stream","\nSWITCHBACK_WORLD_NATIVE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="heldBuildTouch") {
                verifyHeldBuildTouch()
                result.putString("stream","\nHELD_BUILD_TOUCH_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="heldBuildCore") {
                verifyHeldBuildWorkerCore()
                result.putString("stream","\nHELD_BUILD_WORKER_SEED6_HOST_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="buildCommit") {
                verifyBuildTarget(commit=true)
                result.putString("stream","\nBUILD_COMMIT_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="buildTarget") {
                verifyBuildTarget()
                result.putString("stream","\nBUILD_TARGET_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="staleFieldRouteSeed") {
                verifyStaleFieldRouteSeed()
                result.putString("stream","\nSTALE_FIELD_ROUTE_SEED_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="fieldRouteSeed") {
                verifyFieldRouteSeed()
                result.putString("stream","\nFIELD_ROUTE_SEED_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="keyLease") {
                verifyKeyLeaseAfterMenu()
                result.putString("stream","\nKEY_LEASE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="scaffoldCheck") {
                verifyScaffoldCheck()
                result.putString("stream","\nSCAFFOLD_CHECK_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="firstFieldShift") {
                verifyFirstFieldShift()
                result.putString("stream","\nFIRST_FIELD_SHIFT_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="materialNavigation") {
                launchFieldFixture()
                qualifyMaterialInspectorKeyboard(checkNotNull(resumed))
                verifyRecipeRequirementCopy()
                qualifyPackLargeTextBody()
                touch("Info"); target("Field diagnostics"); dialogAction("Journal"); target("Field journal")
                dialogAction("Keep a Spark")
                val guide=scrollDialogTo("a net gain of 1").text.toString()
                check(guide.contains("2 Earth into 1 Stone") && guide.contains("1 carried Lumen"))
                dialogAction("Return to journal"); target("Field journal")
                dialogAction("Save a Copy")
                val exportGuide=scrollDialogTo("last committed save").text.toString()
                check(exportGuide.contains("Manage, then Worlds") && exportGuide.contains("Light Kept"))
                check(find("Choose file")==null)
                dialogAction("Return to journal"); dismissDialog("Field journal","Jump")
                result.putString("stream","\nMATERIAL_NAVIGATION_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="materialInspection") {
                verifyMaterialInspection()
                result.putString("stream","\nMATERIAL_INSPECTION_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="recipeTracking") {
                verifyRecipeTracking()
                result.putString("stream","\nRECIPE_TRACKING_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="packEquip") {
                verifyPackEquip()
                result.putString("stream","\nPACK_EQUIP_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="weatherMotionPreference") {
                verifyWeatherMotionPreference()
                result.putString("stream","\nWEATHER_MOTION_PREFERENCE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="fieldControlsDetached") {
                launch(); button("Jump")
                runOnMainSync {
                    verifyMobileHudStreamFence()
                    val view=checkNotNull(resumed).window.decorView
                    RainwardInputChecks.verify(view.context,view.width,view.height,view.resources.displayMetrics.density,false)
                    verifyControlsSliderSpeech(checkNotNull(resumed))
                    verifyHotbarFocusPaint()
                }
                result.putString("stream","\nFIELD_CONTROLS_DETACHED_NATIVE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="portableDocumentContract") {
                verifyPortableDocumentContractForSmoke()
                result.putString("stream","\nPORTABLE_DOCUMENT_CONTRACT_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="workshopReadyFilter") {
                launch()
                runOnMainSync {
                    val activity=checkNotNull(resumed)
                    verifyWorkshopReadyFilterForSmoke(activity)
                    verifyWorkshopReceiptBodyForSmoke(activity)
                }
                result.putString("stream","\nWORKSHOP_READY_FILTER_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="workshopKeyboard") {
                launch()
                verifyWorkshopKeyboardBoundaryForSmoke(checkNotNull(resumed))
                checkpoint("native-workshop-dpad-boundaries-retained-adjustment-focus-without-craft")
                result.putString("stream","\nWORKSHOP_KEYBOARD_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="earnedBatchEvidence") {
                evidenceClock { verifyEarnedCraft(2,it) }
                result.putString("stream","\nEARNED_BATCH_EVIDENCE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="fieldPackEvidence") {
                evidenceClock { verifyFieldPack(it) }
                result.putString("stream","\nFIELD_PACK_EVIDENCE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="earnedBatch") {
                verifyEarnedCraft(2)
                result.putString("stream","\nEARNED_BATCH_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="earnedCraft") {
                verifyEarnedCraft()
                result.putString("stream","\nEARNED_CRAFT_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="fieldPack") {
                runOnMainSync { verifyHotbarFocusPaint() }
                verifyFieldPack()
                result.putString("stream","\nFIELD_PACK_ANDROID_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="packQuiet") {
                verifyPackQuietAndThumbs()
                result.putString("stream","\nPACK_QUIET_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="miningStatusA11y") {
                verifyMiningStatusA11y()
                result.putString("stream","\nMINING_STATUS_A11Y_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="focusedTrailmark") {
                verifyFocusedTrailmarkMenu()
                result.putString("stream","\nFOCUSED_TRAILMARK_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="surveyEntry") {
                verifySurveyEntry()
                result.putString("stream","\nSURVEY_ENTRY_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="surveyPanel") {
                qualifySurveyPanelNative()
                result.putString("stream","\nSURVEY_PANEL_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="surveyLegend") {
                qualifySurveyLegendNative()
                result.putString("stream","\nSURVEY_LEGEND_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="toolbar") {
                verifyToolbarCrossing()
                result.putString("stream","\nTOOLBAR_CROSSING_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="clipboard") {
                verifyClipboardDiagnostics()
                result.putString("stream","\nCLIPBOARD_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="bell") {
                verifyBellRuntime()
                result.putString("stream","\nBELL_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result)
                return
            }
            if(scenario=="modalClock") {
                verifyModalClock()
                result.putString("stream","\nMODAL_CLOCK_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="optionalInput") {
                runOnMainSync { verifyMobileHudStreamFence() }
                verifyOptionalInput()
                result.putString("stream","\nOPTIONAL_INPUT_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="buildTargetPixels") {
                qualifyBuildTargetNative()
                result.putString("stream","\nBUILD_TARGET_PIXELS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="rainLampAccent") {
                qualifyWetLampNative(verifyWetLampBindingHostChecks())
                result.putString("stream","\nRAIN_LAMP_ACCENT_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="hazardCaption") {
                runOnMainSync { verifyHazardCaptionFit() }
                result.putString("stream","\nHAZARD_CAPTION_NATIVE_MEASURE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="rainfrontCanvas") {
                runOnMainSync { verifyRainfrontCanvasProof() }
                result.putString("stream","\nRAINFRONT_NATIVE_CANVAS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="campFootprintCanvas") {
                runOnMainSync { verifyCampFootprintCanvas() }
                result.putString("stream","\nCAMP_FOOTPRINT_NATIVE_CANVAS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="trailCampCanvas") {
                runOnMainSync { verifyTrailCampCanvas() }
                result.putString("stream","\nTRAIL_CAMP_NATIVE_CANVAS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="trailFlagCanvas") {
                runOnMainSync { verifyTrailFlagCanvas() }
                result.putString("stream","\nTRAIL_FLAG_CANVAS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="moonCanvas") {
                runOnMainSync { verifyMoonCrescentCanvas() }
                result.putString("stream","\nMOON_CRESCENT_CANVAS_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="caveVisual") {
                qualifyCurrentCavePixels({ launch(); button("Jump") },::checkpoint)
                runOnMainSync { verifyCaveStrataCanvas() }
                result.putString("stream","\nCAVE_PIXEL_PROOF_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="wispRuntime") {
                verifyWispRuntime()
                qualifyLumenWispNativePaint()
                result.putString("stream","\nWISP_RUNTIME_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="installedLamp") {
                qualifyInstalledLampNative()
                result.putString("stream","\nINSTALLED_LAMP_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="windwardApron") {
                qualifyWindwardApronNative()
                result.putString("stream","\nWINDWARD_APRON_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="bedline") {
                qualifyBedlineNative()
                result.putString("stream","\nBEDLINE_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="wickReeds") {
                result.putAll(qualifyWickReedsNative())
                result.putString("stream","\nWICK_REEDS_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="recoveryCopy") {
                verifyRecoveryCopyMenu()
                result.putString("stream","\nRECOVERY_COPY_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="slots") {
                verifyWorldSlots()
                result.putString("stream","\nWORLD_SLOTS_SMOKE_PASS: signed seed, separate movement, switch back and preserved original bytes\n")
                finish(Activity.RESULT_OK,result)
                return
            }
            checkpoint("launch-request")
            launch()
            checkpoint("activity-resumed")
            button("Jump"); descriptiveView("Mossbound pick,"); button("Use")
            descriptiveView("Earth, 0 available"); descriptiveView("Lumen, 0 available")
            checkpoint("controls-visible")
            dualThumbWalk()
            checkpoint("movement-injected")
            touch("Craft")
            target("Press stone"); target("Kindle lumen"); target("Mossbound Pick")
            checkpoint("craft-visible")
            dismissDialog("Mossbound Pick", "Craft")
            checkpoint("craft-dismissed")
            openSurvey()
            target("A Light to Come Back To"); target("nearby earth")
            dismissDialog("A Light to Come Back To", "Guard")
            checkpoint("survey-visible-and-dismissed")
            touch("Info")
            target("Field diagnostics"); target("LUMEN Direct Vulkan")
            dismissDialog("Field diagnostics", "Sound")
            checkpoint("diagnostics-visible-and-dismissed")
            val preferences=targetContext.getSharedPreferences("vesper_audio",Context.MODE_PRIVATE)
            val initial=preferences.getBoolean("cues_enabled",true)
            fun confirmSound(expected:Boolean) {
                repeat(25) {
                    if(preferences.getBoolean("cues_enabled",true)==expected) return
                    SystemClock.sleep(80)
                }
                error("Sound toggle preference did not become $expected")
            }
            touch("Sound"); confirmSound(!initial)
            touch("Sound"); confirmSound(initial)
            checkpoint("sound-toggle-verified")
            SystemClock.sleep(1300)
            capture("genesis-smoke.png")
            runOnMainSync { checkNotNull(resumed) { "No active gameplay Activity to pause" }.moveTaskToBack(true) }
            val save=File(targetContext.filesDir,"vesperwake-world-v1.bin")
            var saved=false
            for(i in 0..30) {
                if(save.isFile && save.length()>73) { saved=true; break }
                SystemClock.sleep(200)
            }
            check(saved) { "Activity pause did not write a world save" }
            checkpoint("save-written")
            val encoded=save.readBytes()
            val world=Sandbox.decode(encoded)
            check(encoded.size==74 && world.count(com.shamelessabyss.vesperwake.core.Tile.LUMEN)==0) {
                "Moving and aiming without Use altered the world"
            }
            checkpoint("aim-alone-no-terrain-edit")
            val start=Sandbox.begin(world.seed).x
            check(world.x-start > .65) { "Touch did not move the player right: ${world.x} vs $start" }
            checkpoint("movement-verified-from-save")
            launch()
            button("Jump"); button("Info")
            checkpoint("reopen-verified")
            checkpoint("about-to-finish")
            result.putString("stream","\nGENESIS_SMOKE_PASS: actual two-thumb move and aim, crafting and survey dialogs, diagnostics, sound preference, screenshot, local save and Activity reopen\n")
            finish(Activity.RESULT_OK,result)
        } catch(t:Throwable) {
            if(scenario=="steppeVisual" && !File(targetContext.filesDir,"genesis-steppe-actual.png").exists())
                runCatching { capture("genesis-steppe-failure.png") }
            if(scenario=="slots") runCatching { capture("genesis-world-slots-failure.png") }
            if(scenario=="bell") runCatching { capture("genesis-bell-failure.png") }
            if(scenario=="optionalInput") runCatching { capture("optional-input-failure.png") }
            result.putString("stream","\nGENESIS_SMOKE_FAIL: ${t.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED,result)
        } finally { owner.unregisterActivityLifecycleCallbacks(observer) }
    }
}
