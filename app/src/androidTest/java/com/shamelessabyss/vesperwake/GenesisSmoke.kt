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
        error("No visible focused button: $label")
    }
    private fun touch(label: String, holdMs: Long = 0) {
        if(label=="Info" || label=="Sound") {
            touch("Pause")
            target("Expedition paused")
            dialogAction(if(label=="Info") "Field diagnostics" else "Audio")
            if(label=="Info") { target("Field diagnostics"); return }
            target("Audio")
            dialogAction("Sound"); button("Jump"); return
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
    private data class DockSample(val surface:Rect,val trayTop:Int)
    private fun waitForStableDock() {
        val surface=descriptiveView("Vesperwake world")
        val tray=descriptiveView("Vesperwake inventory hotbar")
        var prior:DockSample?=null
        var stableFrom=-1L
        repeat(100) {
            var current:DockSample?=null
            runOnMainSync {
                if(!surface.isAttachedToWindow || !surface.hasWindowFocus() || !tray.isShown) return@runOnMainSync
                val pane=Rect(); val loc=IntArray(2)
                if(surface.width<=1 || surface.height<=1 || !surface.getLocalVisibleRect(pane)) return@runOnMainSync
                surface.getLocationOnScreen(loc); pane.offset(loc[0],loc[1])
                tray.getLocationOnScreen(loc)
                if(loc[1]>pane.top && loc[1]<pane.bottom && surface.rootWindowInsets!=null)
                    current=DockSample(pane,loc[1])
            }
            val now=SystemClock.uptimeMillis()
            if(current==null || current!=prior) stableFrom=now
            else if(now-stableFrom>=1_500) { checkpoint("stable-thumb-dock"); return }
            prior=current
            SystemClock.sleep(70)
        }
        error("No stable focused world and toolbar geometry for touch injection")
    }
    private fun dualThumbWalk() {
        repeat(2) { attempt ->
            button("Jump") // fixture must hold real window focus before a touch starts
            waitForStableDock()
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
    private class TouchSession(private val send:(MotionEvent)->Boolean):AutoCloseable {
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
    private fun assertOption(label:String,mutate:Boolean) {
        val choice=settingsRow(label)
        if(choice.isChecked) return
        check(mutate && choice.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Option remained unchecked: $label" }
        repeat(20) {
            if(settingsRow(label).isChecked) return
            SystemClock.sleep(80)
        }
        error("Option did not become checked: $label")
    }
    private fun openControls() {
        touch("Info"); target("Field diagnostics"); dialogAction("Controls"); target("Mobile controls")
    }
    private fun verifyOptionalInput() {
        launch(); button("Jump")
        openControls()
        assertOption("Pinch to zoom",true); assertOption("Upper screen camera peek",true)
        dialogAction("Apply"); button("Jump")
        val beforeRecreate=checkNotNull(resumed)
        runOnMainSync { beforeRecreate.recreate() }
        for(i in 0 until 70) { if(resumed!=null && resumed!==beforeRecreate) break; SystemClock.sleep(100) }
        check(resumed!=null && resumed!==beforeRecreate) { "Controls scenario Activity did not recreate" }
        button("Jump"); openControls()
        assertOption("Pinch to zoom",false); assertOption("Upper screen camera peek",false)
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
            touch.place(5,pt(.39f,.28f)); touch.move(5 to pt(.63f,.36f))
            val peek=requireRendered("upper drag changes drawn camera") { it[4]>initial[4] && (it[1]!=0.0||it[2]!=0.0) && neutral(it) }
            capture("optional-camera-peek.png")
            touch.up(5)
            requireRendered("peek release recentered") { it[4]>peek[4] && it[1]==0.0 && it[2]==0.0 && neutral(it) }
        }
        checkpoint("camera-peek-visible-and-recentered")
        val zoomed=session().use { touch ->
            touch.place(5,pt(.40f,.29f)); touch.place(12,pt(.60f,.29f))
            touch.move(5 to pt(.24f,.29f),12 to pt(.76f,.29f))
            val spread=requireRendered("larger drawn units from two upper fingers") {
                it[0]>initial[0]*1.10 && it[3]<initial[3] && it[1]==0.0 && it[2]==0.0 && neutral(it)
            }
            touch.up(5); touch.up(12)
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
        launch(); button("Info")
        val visible=fieldRect(); val y=visible.top+.72f*visible.height()
        val x=visible.left+.17f*visible.width(); val step=visible.width()*.13f
        val info=button("Info")
        session().use { touch ->
            touch.down(3,x,y); touch.move(3 to (x+step to y))
            requireRendered("movement before modal") { it[6]>0 && it[7]==0.0 }
            touch.down(15,info.x,info.y); touch.up(15)
            target("Expedition paused"); dialogAction("Field diagnostics")
            target("Field diagnostics"); touch.up(3)
            dismissDialog("Field diagnostics","Jump")
        }
        val stopped=requireRendered("modal cleared held movement") { neutral(it) }
        val later=requireRendered("no movement across simulation ticks") { it[4]>=stopped[4]+12 && neutral(it) }
        check(later[5]==stopped[5]) { "Player drift after modal canceled input" }
        checkpoint("modal-canceled-held-input")
    }
    private fun verifyToolbarCrossing() {
        launch(); button("Jump")
        val rect=fieldRect()
        val tray=descriptiveView("Vesperwake inventory hotbar")
        val loc=IntArray(2)
        runOnMainSync { tray.getLocationOnScreen(loc) }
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
        launch(); button("Craft"); button("Guard"); button("Pause")
        val proof=java.util.concurrent.atomic.AtomicReference<DrawnPrisma>()
        // Resolve the View outside runOnMainSync: descriptiveView itself calls main.
        val firstField=descriptiveView("Vesperwake world")
        runOnMainSync {
            firstField.setTag(R.id.vesper_prisma_proof,proof)
            val q=ArrayDeque<View>(); q.add(checkNotNull(resumed).window.decorView)
            while(q.isNotEmpty()) {
                val v=q.removeFirst()
                if(v is Button && v.isShown) {
                    check(v.contentDescription?.toString() !in listOf("Jump","Use","Sound","Tool","Info"))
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
        val initial=await("natural launch") { it.tick>20 && it.grounded }
        check(initial.moss==0 && initial.earth==0 && initial.lumen==0 && initial.terrainBatches>0 && initial.cacheBytes in 1..4L*1024*1024)
        waitForStableDock(); capture("prisma-surface.png")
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
            val mine=descriptiveView("Mossbound pick,")
            runOnMainSync { check(mine.performClick()) }
            requireRendered("selecting Mine under held aim stays fenced") { it[7]==1.0 && it[8]==0.0 }
            val fenced=await("held Mine transition for twelve ticks") { it.tick>=neutral.tick+12 }
            check(fenced.moss==0 && fenced.earth==0 && fenced.lumen==0)
            touch.move(5 to (aimX to y))
            requireRendered("neutral rearms automatic Mine") { it[7]==0.0 && it[8]==0.0 }
            touch.move(5 to (aimX to y+radius))
            requireRendered("default deflection automatically mines") { it[7]==1.0 && it[8]==1.0 }
            await("real earned lumen and soil") { it.moss>=1 && it.earth>=4 && it.lumen>=1 }
            touch.up(5)
        }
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
    private fun verifyBellRuntime() {
        seedBellFixture()
        launch(); button("Jump")
        val field=descriptiveView("Vesperwake world")
        val d=java.util.concurrent.atomic.AtomicReference<DrawnBell>()
        runOnMainSync { field.setTag(R.id.vesper_bell_proof,d) }
        try {
            touch("Craft"); dialogAction("The Bell Below:")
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
    override fun onStart() {
        val result=Bundle()
        val owner=targetContext.applicationContext as Application
        owner.registerActivityLifecycleCallbacks(observer)
        try {
            if(scenario=="prisma") {
                verifyPrismaRuntime()
                result.putString("stream","\nPRISMA_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            // Preserve the old aim-only/manual-button gate explicitly. New defaults
            // are exercised separately by the Prisma scenario, not silently disabled.
            ControlStore(targetContext).write(com.shamelessabyss.vesperwake.core.ControlProfile(autoMine=false,stickJump=false))
            if(scenario=="toolbar") {
                verifyToolbarCrossing()
                result.putString("stream","\nTOOLBAR_CROSSING_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="bell") {
                verifyBellRuntime()
                result.putString("stream","\nBELL_NATIVE_SMOKE_PASS\n")
                finish(Activity.RESULT_OK,result); return
            }
            if(scenario=="optionalInput") {
                verifyOptionalInput()
                result.putString("stream","\nOPTIONAL_INPUT_SMOKE_PASS\n")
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
            touch("Survey")
            target("A Light to Come Back To"); target("nearby earth")
            dismissDialog("A Light to Come Back To", "Guard")
            checkpoint("survey-visible-and-dismissed")
            touch("Info")
            target("Field diagnostics"); target("Android Canvas")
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
            if(scenario=="slots") runCatching { capture("genesis-world-slots-failure.png") }
            if(scenario=="bell") runCatching { capture("genesis-bell-failure.png") }
            if(scenario=="optionalInput") runCatching { capture("optional-input-failure.png") }
            result.putString("stream","\nGENESIS_SMOKE_FAIL: ${t.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED,result)
        } finally { owner.unregisterActivityLifecycleCallbacks(observer) }
    }
}
