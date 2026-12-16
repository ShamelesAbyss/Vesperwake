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
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

/** Test APK only: real touches at focused View bounds, visible dialog semantics, and on-disk save. */
class GenesisSmoke : Instrumentation() {
    private var geometry="compact"
    private var scenario="default"
    override fun onCreate(arguments:Bundle?) {
        super.onCreate(arguments)
        geometry=arguments?.getString("geometry") ?: "compact"
        scenario=arguments?.getString("scenario") ?: "default"
        start()
    }
    private fun checkpoint(text:String) {
        sendStatus(1, Bundle().apply { putString("stage",text) })
    }
    @Volatile private var resumed:Activity?=null
    private val observer=object:Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(a:Activity,b:Bundle?) {}
        override fun onActivityStarted(a:Activity) {}
        override fun onActivityResumed(a:Activity) { if(a is MainActivity) resumed=a }
        override fun onActivityPaused(a:Activity) { if(resumed===a) resumed=null }
        override fun onActivityStopped(a:Activity) {}
        override fun onActivitySaveInstanceState(a:Activity,b:Bundle) {}
        override fun onActivityDestroyed(a:Activity) { if(resumed===a) resumed=null }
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
    private fun find(text:String):AccessibilityNodeInfo? {
        val root=uiAutomation.rootInActiveWindow ?: return null
        if (root.packageName?.toString() != targetContext.packageName) return null
        val queue=ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var steps=0
        while(queue.isNotEmpty() && steps++<512) {
            val n=queue.removeFirst()
            if(n.isVisibleToUser && n.text?.toString()?.contains(text,ignoreCase=true)==true) return n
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
                        if (v is Button && v.text.toString() == label && v.isShown && v.isEnabled) {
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
        error("No visible focused button: $label")
    }
    private fun touch(label: String, holdMs: Long = 0) {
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
    private class FocusInterruption:Exception("Android changed window focus mid-gesture")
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
    private fun dualThumbWalk() {
        repeat(2) { attempt ->
            button("Jump") // fixture must hold real window focus before a touch starts
            try { dualThumbAttempt(); return }
            catch(failure:FocusInterruption) {
                checkpoint("external-focus-interruption-${attempt+1}")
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
        val tray=descriptiveView("Vesperwake inventory hotbar")
        val trayLocation=IntArray(2)
        runOnMainSync { tray.getLocationOnScreen(trayLocation) }
        val y=minOf(rect.top+.83f*h,trayLocation[1]-14f)
        check(y>=rect.top+.63f*h) { "Not enough room above the hotbar for independent sticks" }
        val move=Thumb(2,rect.left+.16f*w,y)
        val aim=Thumb(9,rect.left+.84f*w,y)
        val span=minOf(w,h)*.14f
        val stride=move.copy(x=move.x+span)
        val point=aim.copy(y=aim.y+span*.50f,x=aim.x-span*.47f)
        val downAt=SystemClock.uptimeMillis()
        val lost=AtomicBoolean(false)
        val focus=android.view.ViewTreeObserver.OnWindowFocusChangeListener { if(!it) lost.set(true) }
        runOnMainSync {
            check(surface.hasWindowFocus()) { "World lost focus before touch" }
            surface.viewTreeObserver.addOnWindowFocusChangeListener(focus)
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
            capture("dual-stick.png")
            SystemClock.sleep(340)
            inject(MotionEvent.ACTION_POINTER_UP,0,stride,point); fingers=arrayOf(point)
            witnessThumb(move=false,aim=true,lost=lost)
            checkpoint("aim-retained-after-move-release")
            val turn=point.copy(y=point.y+span*.30f)
            inject(MotionEvent.ACTION_MOVE,0,turn); fingers=arrayOf(turn)
            inject(MotionEvent.ACTION_UP,0,turn); fingers=emptyArray()
            witnessThumb(move=false,aim=false,lost=lost)
        } finally {
            if(fingers.isNotEmpty() && !lost.get()) runCatching { inject(MotionEvent.ACTION_CANCEL,0,*fingers) }
            runOnMainSync {
                if(surface.viewTreeObserver.isAlive) surface.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
            }
        }
    }

    private fun capture(name:String) {
        val image=uiAutomation.takeScreenshot() ?: error("Missing $name emulator screenshot")
        try {
            File(targetContext.filesDir,name).outputStream().use { out ->
                check(image.compress(Bitmap.CompressFormat.PNG,100,out))
            }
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
        error("No valid $why in $fileName")
    }
    private fun dialogAction(label:String) {
        var item:AccessibilityNodeInfo?=target(label)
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
    private fun enterSignedSeed(seed:Long) {
        repeat(60) {
            val nodes=ArrayDeque<AccessibilityNodeInfo>()
            val root=uiAutomation.rootInActiveWindow
            if(root?.packageName?.toString()==targetContext.packageName) nodes.add(root)
            var visited=0
            while(nodes.isNotEmpty() && visited++<256) {
                val n=nodes.removeFirst()
                if(n.isVisibleToUser && n.isEditable &&
                    n.contentDescription?.toString()=="World seed, signed 64-bit integer") {
                    val args=Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,seed.toString()) }
                    check(n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)) { "Signed seed editor rejected the value" }
                    return
                }
                for(i in 0 until n.childCount.coerceAtMost(40)) n.getChild(i)?.let { nodes.add(it) }
            }
            SystemClock.sleep(150)
        }
        error("No visible signed seed editor")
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
    private fun worlds() {
        touch("Survey"); target("A Light to Come Back To")
        dialogAction("Manage"); target("Session trailmarks")
        dialogAction("Worlds"); target("Expeditions")
        // Do not mistake the loading dialog, which has the same title, for the ready list.
        target("Original world")
    }
    private fun verifyWorldSlots() {
        val original="vesperwake-world-v1.bin"
        val second="vesperwake-world-slot-1.bin"
        val chosen=-237_019L
        check(!File(targetContext.filesDir,second).exists()) { "World 1 scenario needs fresh app data" }
        launch(); button("Jump"); dualThumbWalk()
        runOnMainSync { checkNotNull(resumed).moveTaskToBack(true) }
        val baseline=awaitSlot(original,"original after actual movement") { it.x-Sandbox.begin(it.seed).x > .65 }
        check(baseline.world.seed!=chosen)
        checkpoint("slot-original-decoded")
        launch(); worlds()
        target("Original world · seed ${baseline.world.seed} · active")
        val old=checkNotNull(resumed)
        dialogAction("World 1 · empty"); target("Start World 1"); enterSignedSeed(chosen); dialogAction("Create")
        switchObserved(old,"ONE")
        val fresh=awaitSlot(second,"chosen signed world") { it.seed==chosen }
        check(fresh.world.x==Sandbox.begin(chosen).x)
        worlds(); target("World 1 · seed $chosen · active"); dismissDialog("Expeditions","Survey")
        val parked=awaitSlot(original,"parked original after switch") {
            it.seed==baseline.world.seed && it.x==baseline.world.x
        }
        checkpoint("slot-new-signed-seed-decoded")
        dualThumbWalk()
        runOnMainSync { checkNotNull(resumed).moveTaskToBack(true) }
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
    }
    override fun onStart() {
        val result=Bundle()
        val owner=targetContext.applicationContext as Application
        owner.registerActivityLifecycleCallbacks(observer)
        try {
            if(scenario=="slots") {
                verifyWorldSlots()
                result.putString("stream","\nWORLD_SLOTS_SMOKE_PASS: signed seed, separate movement, switch back and preserved original bytes\n")
                finish(Activity.RESULT_OK,result)
                return
            }
            checkpoint("launch-request")
            launch()
            checkpoint("activity-resumed")
            button("Jump"); button("Tool"); button("Use")
            descriptiveView("Earth, 0 available"); descriptiveView("Lumen, 0 available")
            checkpoint("controls-visible")
            dualThumbWalk()
            checkpoint("movement-injected")
            touch("Craft")
            target("Press stone"); target("Kindle lumen"); target("Mossbound Pick")
            checkpoint("craft-visible")
            dismissDialog("Mossbound Pick", "Craft")
            checkpoint("craft-dismissed")
            touch("Survey")
            target("A Light to Come Back To"); target("nearby earth")
            dismissDialog("A Light to Come Back To", "Guard")
            checkpoint("survey-visible-and-dismissed")
            touch("Info")
            target("Field diagnostics"); target("Android Canvas")
            dismissDialog("Field diagnostics", "Sound")
            checkpoint("diagnostics-visible-and-dismissed")
            val preferences=targetContext.getSharedPreferences("vesper_audio",Context.MODE_PRIVATE)
            val initial=preferences.getBoolean("cues_enabled",false)
            fun confirmSound(expected:Boolean) {
                repeat(25) {
                    if(preferences.getBoolean("cues_enabled",false)==expected) return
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
            if(scenario=="slots") runCatching { capture("genesis-world-slots-failure.png") }
            result.putString("stream","\nGENESIS_SMOKE_FAIL: ${t.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED,result)
        } finally { owner.unregisterActivityLifecycleCallbacks(observer) }
    }
}
