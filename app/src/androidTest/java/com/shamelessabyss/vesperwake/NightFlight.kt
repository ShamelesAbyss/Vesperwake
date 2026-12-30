// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.widget.Button
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.WorldSlots
import java.io.DataInputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

/** Disposable River guest only. JNI earns each checkpoint. From the chapel,
 * roost or hearth onward, use the focused window, live cues and presented Vulkan poses. */
internal class NightFlight(private val test: Instrumentation, private val nightjar: Boolean,
                          private val kilnwing: Boolean = false) {
    private val context = test.targetContext
    private val folder = File(context.filesDir, "journey")
    private val name = if (kilnwing) "kilnwing" else if (nightjar) "nightjar" else "reliquary"
    private val log = File(folder, "$name.tsv")
    private val pose = AtomicReference<DrawnPrisma>()
    private val slot = if (kilnwing) WorldSlot.THREE else if (nightjar) WorldSlot.TWO else WorldSlot.ONE
    private val seed = if (nightjar) 21L else 142L
    private val siblings = linkedMapOf<WorldSlot, ByteArray>()
    private lateinit var initial: Sandbox
    private val directory = SlotDirectory(context.filesDir.toPath())
    private val prefs = expeditionPreferences(context)
    private val ui = test.uiAutomation
    private val area = Rect()
    private val hit = Rect()
    private var radius = 0f
    private lateinit var jump: Button

    private fun report(event: String, p: DrawnPrisma? = pose.get()) {
        log.appendText("${SystemClock.uptimeMillis()}\t${p?.tick}\t${p?.x}\t${p?.y}\t${p?.lumen}\t$event\n")
    }

    private fun verifySlot(landing: Boolean): Sandbox {
        check(prefs.getString("active", null) == slot.name)
        val files = directory.files(slot)
        val opening = WorldSlots.inspect(slot, files)
        val world = checkNotNull(opening.world)
        val bytes = checkNotNull(files.primary.bytes)
        val binding = HeroIdentity.binding(DataInputStream(bytes.inputStream()))
        check(opening.mayAutosave && world.usesContinentalGenerator && world.seed == seed)
        val id = if (nightjar) "21212121-2121-2121-2121-212121212121" else "23232323-2323-2323-2323-232323232323"
        check(binding == "continental/${world.savedTerrainProfile}/$id/$seed/0")
        if (kilnwing) {
            check(world.tile(-20, -13) == Tile.LUMEN && world.tile(37, -3) == Tile.LUMEN)
            for (y in -6..-3) check(world.tile(38, y) == Tile.STONE)
            check(world.count(Tile.STONE) == 0 && world.count(Tile.LUMEN) == 0)
            check(if (landing) world.x in 38.0..<39.0 else abs(world.x - 37.5) < .05)
            check(abs(world.y + .72 + (if (landing) 6 else 3)) < .085)
            return world
        }
        if (nightjar) {
            check(world.tile(-20, -13) == Tile.LUMEN && abs(world.y + .72 + 9) < .085)
            check(if (landing) world.x in -24.0..-22.0 else abs(world.x + 21.5) < .05)
            return world
        }
        check(world.count(Tile.LUMEN) == 4)
        for (x in listOf(299, 303)) {
            check(world.tile(x, 49) == Tile.STONE && world.tile(x, 73) == Tile.LUMEN)
        }
        check(world.x.toInt() == if (landing) 302 else 301)
        check(abs(world.y + .72 - (if (landing) 6 else 76)) < .085)
        return world
    }

    /** Runs before launching MainActivity. A cold leg can only open this
     * scenario's verified save. It cannot create or replace a checkpoint. */
    fun prepare(cold: Boolean): String {
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT && BuildConfig.NIGHTFALL &&
            context.packageName == "com.shamelessabyss.vesperwake.qa.river")
        if (nightjar) {
            val first = File(folder, "reliquary.tsv")
            check(first.isFile && first.readText().contains("reopened east lip"))
            siblings[WorldSlot.ONE] = checkNotNull(directory.files(WorldSlot.ONE).primary.bytes)
            check(directory.open(WorldSlot.ONE).let { it.mayAutosave && it.seed == 142L })
        }
        if (kilnwing) {
            val second = File(folder, "nightjar.tsv")
            check(second.isFile && second.readText().contains("cold=true"))
            siblings[WorldSlot.TWO] = checkNotNull(directory.files(WorldSlot.TWO).primary.bytes)
            check(directory.open(WorldSlot.TWO).let { it.mayAutosave && it.seed == 21L })
        }
        val strike = File(context.filesDir, "river-swoop.bin")
        val hearth = File(context.filesDir, "river-kilnwing.bin")
        if (cold) {
            check(log.isFile && log.readText().contains("manual save verified"))
            initial = verifySlot(true)
            return if (nightjar && !kilnwing) HighboughJourney.restoreSwoop(test, strike.readBytes()) else ""
        }
        val previous = siblings.keys.lastOrNull()
        check(prefs.getString("active", null) == previous?.name && !log.exists() &&
            directory.slots().all { it in siblings || directory.files(it).vacant }) {
            "$name requires a disposable River installation and vacant ${slot.displayName}"
        }
        lateinit var checkpoint: ByteArray
        fun store(file: File, bytes: ByteArray) {
            check(file.createNewFile())
            file.outputStream().use { it.write(bytes); it.fd.sync() }
            check(bytes.contentEquals(file.readBytes()))
        }
        val native = when {
            // Fork only the paid save made during the preceding roost leg.
            // Neither the player pose nor the terrain is supplied by this test.
            kilnwing -> {
                checkpoint = hearth.readBytes()
                ""
            }
            nightjar -> HighboughJourney.nightjarAndKiln(test,
                afterStrike = { store(strike, it) }, hearth = { store(hearth, it) }) { checkpoint = it }
            else -> TwinLampJourney.verifyReliquary(test) { checkpoint = it }
        }
        WorldLane.worker.submit {
            val result = directory.createContinentalWithReceipt(slot, checkpoint)
            check(result.status == WorldCreationStatus.CREATED)
            check(prefs.edit().putString("active", slot.name).commit())
        }.get(10, TimeUnit.SECONDS)
        initial = verifySlot(false)
        folder.mkdirs()
        log.writeText("uptime_ms\ttick\tx\ty\tlumen\tevent\n")
        report(if (kilnwing) "JNI checkpoint seed=21 hearth=37,-3 stone=4"
            else if (nightjar) "JNI checkpoint seed=21 planted=-19 floor=-9"
            else "JNI checkpoint seed=142 stone=2 lamps=2 floor=76")
        return native
    }

    private fun image(stage: String, bitmap: Bitmap = checkNotNull(ui.takeScreenshot())) {
        try {
            val capture = File(folder, "$name-$stage.png")
            check(capture.createNewFile()) { "Duplicate flight capture ${capture.name}" }
            capture.outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            report("image ${capture.name}")
        } finally { bitmap.recycle() }
    }

    private fun await(stage: String, matches: (DrawnPrisma) -> Boolean): DrawnPrisma {
        val deadline = SystemClock.uptimeMillis() + 15_000
        do {
            val p = pose.get()
            if (p != null && matches(p)) return p
            SystemClock.sleep(8)
        } while (SystemClock.uptimeMillis() < deadline)
        val p = pose.get()
        error("Timed out waiting for $stage at tick ${p?.tick}, position ${p?.x},${p?.y}, heroSlot=${p?.heroSlot}")
    }

    private fun shown(expected: ReliquaryCue) = shown(expected.spoken.takeIf { expected.button })

    private fun shown(spoken: String?): Boolean {
        return jump.isShown && jump.isEnabled && jump.hasWindowFocus() &&
            jump.contentDescription.toString() == "Jump" && jump.tooltipText?.toString() == (spoken ?: "Jump") &&
            (Build.VERSION.SDK_INT < 30 || jump.stateDescription?.toString() == spoken)
    }
    private fun cue(expected: ReliquaryCue): Boolean {
        var ready = false
        test.runOnMainSync { ready = shown(expected) }
        return ready
    }

    private fun checkSail(p: DrawnPrisma, captured: Boolean = true) {
        check(!p.grounded && p.heroSlot in 42..45) {
            "Expected an open sail at tick ${p.tick}, got heroSlot=${p.heroSlot}"
        }
        val label = if (captured) "open sail" else "uncaptured sail"
        report("$label heroSlot=${p.heroSlot}", p)
    }

    // The Android input service may hold a caller while a transaction
    // finishes. Record the presented pose and the accessible button on
    // the UI thread together, including frames while a tap is in flight.
    private inner class FlightTrace(private val ground:Double):Runnable, AutoCloseable {
        private val rise=AtomicReference<DrawnPrisma>()
        private val fold=AtomicReference<DrawnPrisma>()
        private val lift=AtomicReference<DrawnPrisma>()
        private val crest=AtomicReference<DrawnPrisma>()
        private val slow=AtomicReference<DrawnPrisma>()
        private val later=AtomicReference<DrawnPrisma>()
        private val west=AtomicReference<DrawnPrisma>()
        @Volatile private var westOf=Double.NEGATIVE_INFINITY
        @Volatile private var lastAir:DrawnPrisma?=null
        @Volatile private var lastSail:DrawnPrisma?=null
        private var armed:DrawnPrisma?=null
        private var issued=0L
        private val startTick=pose.get()?.tick ?: Long.MIN_VALUE
        // Observe four distinct grounded game ticks after a screenshot.
        // This also gives the driver time to retire its readback before the
        // two taps. Neither the game clock nor the pilot is held in place.
        private val ready=CountDownLatch(if(nightjar && !kilnwing)4 else 1)
        private val glideOffered=CountDownLatch(1)
        private var lastTick=Long.MIN_VALUE
        private var closed=false

        // Vulkan publishes the button and pose in its own frame callback.
        // If ours ran first, read again after this dispatch, before waiting
        // for another vsync. Both callbacks run on the UI thread.
        private val afterFrame=Runnable { if(!closed) observe() }
        // Choreographer can order the test before the world callback. A
        // changed button invalidates NightDeck. Sample it in this traversal
        // before software Vulkan and the next UI dispatch can separate them.
        private val beforeDraw=ViewTreeObserver.OnPreDrawListener {
            if(!closed) observe()
            true
        }
        private lateinit var tree:ViewTreeObserver

        init {
            test.runOnMainSync {
                tree=jump.viewTreeObserver
                tree.addOnPreDrawListener(beforeDraw)
                jump.postOnAnimation(this)
            }
        }

        override fun run() {
            if(closed)return
            observe()
            // The second descent sample can precede steering. Keep the
            // post-dispatch read alive while a west drag is outstanding.
            if(later.get()==null || (westOf.isFinite() && west.get()==null)) {
                jump.removeCallbacks(afterFrame)
                jump.post(afterFrame)
            }
            jump.postOnAnimation(this)
        }

        private fun observe() {
            val p=pose.get()
            if(p!=null && p.tick>lastTick) {
                lastTick=p.tick
                if(p.grounded) {
                    if(p.tick>startTick && ready.count!=0L && shown(ReliquaryCue.NONE))ready.countDown()
                } else {
                    lastAir=p
                    if(p.y<ground-.5 && shown(ReliquaryCue.GLIDE) && rise.compareAndSet(null,p)) {
                        glideOffered.countDown()
                    }
                    val rising=rise.get()
                    // The arrow starts before the last bit of lift runs out.
                    // Keep that rising body separate from the ordinary sail
                    // and require the live steering cue on the latter.
                    if(kilnwing && rising!=null && p.tick>rising.tick && p.x in 37.0..<38.0) {
                        if(p.heroSlot in 316..319 && p.y+.72 > -6.35 && p.y+.72 <= -3.0)
                            lift.compareAndSet(null,p)
                        if(lift.get()!=null && p.heroSlot in 42..45 && p.y+.72 < -6.1 &&
                            shown("Steer right onto the ledge. Tap Jump to fold.")) {
                            crest.compareAndSet(null,p)
                        }
                    }
                    if(rising!=null && p.tick>rising.tick && shown(ReliquaryCue.FOLD)) {
                        // The first Fold acknowledgement may still show Jump.
                        if(p.heroSlot in 42..45) {
                            fold.compareAndSet(null,p)
                            lastSail=p
                            if(p.x<=westOf)west.compareAndSet(null,p)
                        }
                        if(p.tick>=rising.tick+32 && p.y<ground-.65)slow.compareAndSet(null,p)
                        val a=slow.get()
                        if(a!=null && p.tick>=a.tick+6)later.compareAndSet(null,p)
                    }
                }
            }
        }

        private fun frame(stage:String,ref:AtomicReference<DrawnPrisma>):DrawnPrisma {
            await(stage) { ref.get()!=null }
            return checkNotNull(ref.get())
        }
        fun readyToJump() {
            check(ready.await(15, TimeUnit.SECONDS)) { "No fresh grounded Jump after capture at tick ${pose.get()?.tick}" }
        }
        fun rising():DrawnPrisma {
            check(glideOffered.await(15, TimeUnit.SECONDS)) { "Timed out waiting for Glide offered at tick ${pose.get()?.tick}" }
            return checkNotNull(rise.get())
        }
        // Wait for the actual open-wing slot before the compositor readback.
        // A late offer that has already landed supplies no evidence.
        fun sailOrLanding(rising:DrawnPrisma):DrawnPrisma? {
            val p=await("open sail or landing after Glide") {
                fold.get()!=null || (it.grounded && it.tick>rising.tick)
            }
            if(!p.grounded)return checkNotNull(fold.get())
            report("landing before sail capture / rise="+rising.tick,p)
            return null
        }

        // Measure once while centred. From that point the longest observed
        // drag to a presented westward sail took 19 ticks. Reserve 22 ticks
        // at the maximum descent speed, including dispatch and observation.
        // A short glide must land on the unchanged roost before another tap.
        fun readyToSteer():Boolean {
            val first=checkNotNull(fold.get())
            val p=await("presented descent with room to steer or touchdown") {
                val a=slow.get()
                (a!=null && it.tick>=a.tick && !it.grounded && it.heroSlot in 42..45 &&
                    ground-it.y>=22*.043001) || (it.grounded && it.tick>first.tick)
            }
            val sample=slow.get()
            if(sample!=null)check(!sample.grounded && sample.heroSlot in 42..45)
            if(!p.grounded)return true
            // A late sample can never excuse an invalid measured descent.
            if(later.get()!=null)verify(captured=false)
            report("landed before steering / rise="+rise.get()?.tick+" fold="+first.tick+
                " first="+sample?.tick+" height="+sample?.let { ground-it.y },p)
            return false
        }
        // Retain the first actually drawn westward glide, even if the
        // instrumentation thread wakes on a later frame. A grounded frame
        // can only stop the drag, never satisfy the airborne assertion.
        fun aimWest(start:DrawnPrisma) {
            armed=pose.get()
            westOf=start.x-.66
            issued=SystemClock.uptimeMillis()
        }
        fun westInFlight(start:DrawnPrisma,center:()->Unit):DrawnPrisma {
            val dispatch=SystemClock.uptimeMillis()-issued
            val returned=pose.get()
            val end=try {
                await("west in flight or touchdown") {
                    west.get()!=null || it.grounded || it.x<=start.x-1.5
                }
            } finally { center() }
            // A raw pose can hit the brake limit before the UI observer
            // runs. Sample only a still-current frame, never a later tick.
            val terminal=end.grounded || end.x<=start.x-1.5
            if(terminal && !end.grounded && west.get()==null) {
                test.runOnMainSync { if(pose.get()===end)observe() }
            }
            val sample=checkNotNull(west.get()?.takeIf { !terminal || it.tick<=end.tick }) {
                fun at(p:DrawnPrisma?)=p?.let { "${it.tick}:${it.x},${it.y}/${it.heroSlot}/ground=${it.grounded}" }
                "No west sail before braking at tick=${end.tick} x=${end.x} y=${end.y} ground=${end.grounded}"+
                    " goal=$westOf rise=${rise.get()?.tick} fold=${fold.get()?.tick}"+
                    " descent=${slow.get()?.tick}..${later.get()?.tick} move=${at(armed)}->${at(returned)} in ${dispatch}ms"+
                    " lastAir=${at(lastAir)} lastFoldSail=${at(lastSail)}"
            }
            check(sample.tick>start.tick && !sample.grounded && sample.x<=start.x-.66 &&
                sample.heroSlot in 42..45)
            return sample
        }
        fun kestrel()=frame("Kestrel in the heated column",lift)
        fun clearance()=frame("Kilnwing sail and east arrow",crest)
        // A cold compact guest can expose Glide for the first time very
        // late in the jump. A single late frame cannot prove the rate. Only
        // another complete flight from this same save and landing may do so.
        fun completeDescent():Boolean {
            val first=checkNotNull(fold.get())
            val end=await("two presented sail frames or a landing") {
                later.get()!=null || (it.grounded && it.tick>first.tick)
            }
            if(later.get()!=null)return true
            check(end.grounded && end.tick>first.tick)
            report("glide landed before two descent samples / fold="+first.tick+
                " first="+slow.get()?.tick+" landing="+end.tick,end)
            return false
        }
        fun verify(captured:Boolean=true) {
            val a=frame("slow fall",slow)
            val b=frame("continued slow fall",later)
            val rate=(b.y-a.y)/(b.tick-a.tick)
            check(rate>0 && rate<=.043001) { "Nightjar fall was $rate tiles/tick" }
            // These are the accepted frames used to measure the fall. The
            // first input acknowledgement can still show the jump pose.
            checkSail(a,captured)
            checkSail(b,captured)
            val label=if(captured)"Fold held" else "Uncaptured Fold"
            report("$label from ${a.tick} to ${b.tick} fall=$rate")
        }

        override fun close() {
            test.runOnMainSync {
                closed=true
                if(tree.isAlive)tree.removeOnPreDrawListener(beforeDraw)
                jump.removeCallbacks(this)
                jump.removeCallbacks(afterFrame)
            }
        }
    }

    private fun touch() = GenesisSmoke.TouchSession { ui.injectInputEvent(it, false) }

    private fun tapJump() {
        touch().use {
            it.down(9, hit.exactCenterX(), hit.exactCenterY())
            it.up(9)
        }
    }

    private fun steer(strength: Float, ready: (DrawnPrisma) -> Boolean, reached: (DrawnPrisma) -> Boolean) {
        val x = area.left + area.width() * .19f
        val y = area.top + area.height() * .80f
        touch().use { fingers ->
            fingers.down(2, x, y)
            await("steering window", ready)
            fingers.move(2 to (x + radius * strength to y))
            val edge = await("sideways displacement", reached)
            // Center the stick before releasing it. A system pointer-up may
            // wait for the compositor while another few ticks still advance.
            fingers.move(2 to (x to y))
            fingers.up(2)
            report("braked horizontal input from tick ${edge.tick} at ${edge.x}")
        }
    }

    private fun verifyPendant(field: View, p: DrawnPrisma) {
        // Read the real compositor at the known natural roof of this save.
        // Exclude the HUD, water, cursor, and the lamp tiles on either side.
        val area=Rect()
        test.runOnMainSync {
            val input=field.tag as DoubleArray
            val scale=input[0]
            val pos=IntArray(2)
            field.getLocationOnScreen(pos)
            val mid=pos[0]+field.width/2+((300.5-p.x-input[1])*scale).roundToInt()
            val top=pos[1]+field.height/2+((72.0-p.y-input[2])*scale).roundToInt()
            val radius=(scale*.82).roundToInt()
            area.set(mid-radius,top,mid+radius,top+(scale*2.6).roundToInt())
        }
        val frame=checkNotNull(ui.takeScreenshot())
        val pixels=if(frame.config==Bitmap.Config.HARDWARE)
            checkNotNull(frame.copy(Bitmap.Config.ARGB_8888,false)) else frame
        var lit=0
        try {
            check(area.intersect(0,0,pixels.width,pixels.height))
            for(x in area.left until area.right) for(y in area.top until area.bottom) {
                val c=pixels.getPixel(x,y)
                val red=c ushr 16 and 255
                val green=c ushr 8 and 255
                val blue=c and 255
                if(green>=200 && blue>=156 && green-red>=78)lit++
            }
        } finally {
            if(pixels!==frame)pixels.recycle()
            image("chandelier",frame)
        }
        report("CHN1_VISIBLE rect=$area turquoise=$lit",p)
        check(lit>=8){"Paid glow lost behind the cave wall at $area, turquoise pixels=$lit"}
    }

    private fun climb(field:View, start: DrawnPrisma, cold: Boolean): DrawnPrisma {
        fun landed(p: DrawnPrisma) = p.grounded && p.x.toInt() == 302 && abs(p.y + .72 - 6) < .085
        if (cold) {
            check(landed(start))
            await("ordinary Jump on reopening") { landed(it) && cue(ReliquaryCue.NONE) }
            image("reopened")
            report("reopened east lip")
            return start
        }
        check(abs(start.x - 301.5) < .05 && abs(start.y + .72 - 76) < .085)
        await("Lift") { it.grounded && cue(ReliquaryCue.LIFT) }
        image("lift")
        // Wait on the paid floor while the Lift button is still live.
        // The witness is the accepted scene command, not a second query.
        val pendant = await("lit chapel Chandelier") {
            it.tick > start.tick && it.grounded && it.chandelierStage == 1 &&
                abs(it.x - 301.5) < .05 && abs(it.y + .72 - 76) < .085 && cue(ReliquaryCue.LIFT)
        }
        check(pendant.nativeSeed == 142L && pendant.lumen == 4)
        verifyPendant(field,pendant)
        report("CHN1_DRAW_PASS seed=${pendant.nativeSeed} floor=76 stage=${pendant.chandelierStage} lumen=${pendant.lumen} tick=${pendant.tick}", pendant)
        report("Lift / tap Jump")
        tapJump()
        await("rising with Brake") { !it.grounded && it.y < 59 && cue(ReliquaryCue.BRAKE) }
        // Defer PNG encoding until both hands are free.
        val frames = linkedMapOf<String, Bitmap>()
        try {
            frames["brake"] = checkNotNull(ui.takeScreenshot())
            report("Brake / tap Jump")
            tapJump()
            val stopped = await("braked in air") { !it.grounded && cue(ReliquaryCue.LIFT) }
            val falling = await("fall after brake") { !it.grounded && it.y > stopped.y + .1 }
            check(falling.y < 70)
            frames["resume"] = checkNotNull(ui.takeScreenshot())
            report("Lift in air / tap Jump")
            tapJump()
            await("resumed with Brake") { !it.grounded && it.y < stopped.y - 2 && cue(ReliquaryCue.BRAKE) }
            report("climbing again")
            // Only steer in the final narrow bore. The wall keeps us in
            // the shaft until the actor's feet clear the surface.
            steer(.42f, { it.y < 9 && !it.grounded }, { it.x >= 302.26 })
            val end = await("east landing") { landed(it) && cue(ReliquaryCue.NONE) }
            for ((stage, bitmap) in frames) image(stage, bitmap)
            return end
        } finally {
            for (bitmap in frames.values) if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun glide(start: DrawnPrisma, cold: Boolean): DrawnPrisma {
        await("ordinary Jump on Moonfir soil") { it.grounded && cue(ReliquaryCue.NONE) }
        image(if (cold) "reopened" else "roost")
        // Keep a thumb on the floating stick throughout the two Jump taps.
        // Each tap is a distinct Android pointer-down/up pair. Closing the
        // whole gesture between taps can block on a compositor sync long
        // enough for an ordinary jump to land on software Vulkan.
        val x = area.left + area.width() * .19f
        val y = area.top + area.height() * .80f
        val attempts=3
        for(attempt in 1..attempts) {
            var witnessed=false
            touch().use { fingers ->
                fingers.down(2, x, y)
                report("grounded / stick held / tap Jump")
                FlightTrace(start.y).use flight@ { trace ->
                    // Let the software compositor finish the preceding screenshot.
                    // Wake on live cues; only the test thread ever injects input.
                    trace.readyToJump()
                    val begin = SystemClock.uptimeMillis()
                    fingers.down(9, hit.exactCenterX(), hit.exactCenterY())
                    fingers.up(9)
                    val rising = trace.rising()
                    val gap = SystemClock.uptimeMillis() - begin
                    // Jump fires on DOWN. Leave the stick centered, get the
                    // sail immediately and defer all disk I/O until braking.
                    fingers.down(9, hit.exactCenterX(), hit.exactCenterY())
                    val open = trace.sailOrLanding(rising)
                    if (open == null) {
                        fingers.up(9)
                        return@flight
                    }
                    // Take the compositor readback only after centering.
                    // Blocking on it before the drag can use up the remaining
                    // airtime on a software Vulkan guest. Keep Jump held.
                    var west: DrawnPrisma? = null
                    val screen = try {
                        if (cold) {
                            // A readback can occupy the entire compact descent on
                            // software Vulkan. Observe both real Fold frames first.
                            // Only the flight that supplies them can supply the PNG.
                            if (!trace.completeDescent()) return@flight
                            val atCapture=checkNotNull(pose.get())
                            if (atCapture.grounded) {
                                // A late screenshot must never excuse a bad descent.
                                trace.verify(captured=false)
                                report("compact glide landed before readback",atCapture)
                                return@flight
                            }
                            check(atCapture.heroSlot in 42..45) {
                                "Lost open sail before compact capture at tick ${atCapture.tick}"
                            }
                        } else {
                            if (!trace.readyToSteer()) return@flight
                            trace.aimWest(start)
                            fingers.move(2 to (x - radius*.80f to y))
                            west = trace.westInFlight(start) { fingers.move(2 to (x to y)) }
                            // A completed drag cannot replace the rate check.
                            check(trace.completeDescent()) { "Missing descent after westward steer" }
                        }
                        checkNotNull(ui.takeScreenshot())
                    } finally { fingers.up(9) }
                    try {
                        report("second contact issued after ${gap}ms / attempt=$attempt",rising)
                        report("Glide at ${rising.tick} / second tap after ${gap}ms / Fold at ${open.tick}",open)
                        if (west != null) report("steered west in flight",west)
                        trace.verify()
                        image(if(cold)"return-flight" else "flight",screen)
                        witnessed=true
                    } finally {
                        if(!screen.isRecycled)screen.recycle()
                    }
                }
                fingers.up(2)
            }
            if(witnessed)break
            val rest=await("unchanged roost after missed samples") { it.grounded && cue(ReliquaryCue.NONE) }
            check(attempt<attempts && rest.nativeSeed==start.nativeSeed &&
                abs(rest.x-start.x)<.05 && abs(rest.y-start.y)<.085 &&
                rest.stone==start.stone && rest.lumen==start.lumen &&
                rest.moss==start.moss && rest.earth==start.earth) {
                "No complete glide from the unchanged roost in $attempt attempts"
            }
        }
        val end = await("Moonfir landing") { it.grounded && cue(ReliquaryCue.NONE) }
        check(abs(end.y + .72 + 9) < .085)
        check(if (cold) abs(end.x - start.x) < .05 else end.x in -24.0..-22.0)
        return end
    }

    private fun kiln(start: DrawnPrisma, cold: Boolean): DrawnPrisma {
        fun landed(p: DrawnPrisma) = p.grounded && p.x in 38.0..<39.0 && abs(p.y + .72 + 6) < .085
        if (cold) {
            check(landed(start))
            val end = await("Kilnwing ledge after restart") {
                it.tick > start.tick && landed(it) && cue(ReliquaryCue.NONE)
            }
            image("reopened")
            report("reopened Kilnwing ledge")
            return end
        }
        await("Kilnwing foot") { it.grounded && cue(ReliquaryCue.NONE) }
        image("hearth")
        val x = area.left + area.width() * .19f
        val y = area.top + area.height() * .80f
        val frames = linkedMapOf<String, Bitmap>()
        try {
            lateinit var receipt: String
            touch().use { fingers ->
                fingers.down(2, x, y)
                fun jumpContact() {
                    fingers.down(9, hit.exactCenterX(), hit.exactCenterY())
                    fingers.up(9)
                }
                FlightTrace(start.y).use { trace ->
                    report("Kilnwing foot / stick held / tap Jump")
                    jumpContact()
                    val rising = trace.rising()
                    jumpContact()
                    val lift = trace.kestrel()
                    frames["kestrel"] = checkNotNull(ui.takeScreenshot())
                    check(lift.tick > rising.tick && lift.nativeSeed == seed && lift.stone == 0 && lift.lumen == 0)
                    report("Kestrel lift heroSlot=${lift.heroSlot}", lift)
                    val crest = trace.clearance()
                    check(crest.y < start.y - 3.1 && crest.tick > lift.tick && crest.nativeSeed == seed)
                    checkSail(crest)
                    report("Glide at ${rising.tick} / east arrow at ${crest.tick} height=${crest.y}")
                    // The current holds us here until steering. Both readbacks
                    // precede the drag; PNG compression follows touchdown.
                    await("held in the updraft") {
                        !it.grounded && it.tick > crest.tick && it.x in 37.0..<38.0 && it.y + .72 < -6.0
                    }
                    frames["flight"] = checkNotNull(ui.takeScreenshot())
                    fingers.move(2 to (x + radius * .40f to y))
                    val edge = await("crossed the lip") { it.x >= 38.25 }
                    fingers.move(2 to (x to y))
                    report("steered east to ${edge.x} at ${edge.tick}")
                    receipt = "KESTREL_DRAW_PASS seed=21 column=37 lift=${lift.heroSlot} sail=${crest.heroSlot}"
                }
                fingers.up(2)
            }
            // A grounded frame may still carry the stick sample from the
            // last steering step. Compare the save with a stationary ledge,
            // after release, before either PNG can block this thread.
            val released = checkNotNull(pose.get()).tick
            var anchor: DrawnPrisma? = null
            val end = await("stationary Kilnwing landing") { p ->
                val prior = anchor
                if (p.tick <= released || !landed(p) || !cue(ReliquaryCue.NONE)) {
                    anchor = null
                    false
                } else if (prior == null || p.tick < prior.tick || p.x != prior.x || abs(p.y - prior.y) > .00001) {
                    anchor = p
                    false
                } else {
                    p.tick >= prior.tick + 4
                }
            }
            report("Kilnwing still from ${checkNotNull(anchor).tick} after release at $released", end)
            for ((stage, bitmap) in frames) image(stage, bitmap)
            report(receipt, end)
            test.sendStatus(1, Bundle().apply { putString("stage", receipt) })
            return end
        } finally {
            for (bitmap in frames.values) if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    // Only after the vertical return flight and its landing checks. Retrace
    // a fraction of the Moonfir approach east, away from the outer edge.
    // The Kilnwing landing is one block wide and never hosts this test.
    private fun walkFromRoost(landing: DrawnPrisma) {
        val idle = await("Moonfir idle after landing") {
            it.tick > landing.tick && it.grounded && it.heroSlot in 12..17
        }
        report("roost idle heroSlot=${idle.heroSlot}", idle)
        val x = area.left + area.width() * .19f
        val y = area.top + area.height() * .80f
        val frames = linkedMapOf<String, Bitmap>()
        try {
            touch().use { fingers ->
                fingers.down(2, x, y)
                fingers.move(2 to (x + radius * .28f to y))
                fun walking(after: DrawnPrisma, stage: String): DrawnPrisma {
                    val step = await(stage) {
                        check(it.x < idle.x + 1.0) { "Left the short Moonfir walk at ${it.x}" }
                        it.tick > after.tick && it.grounded && it.x > after.x + .12 &&
                            it.heroSlot in 18..29 && it.heroSlot != after.heroSlot
                    }
                    // The compositor can advance during capture. Keep the
                    // accepted tick and slot with the triggering observation.
                    // Center immediately on the second witness, before a
                    // software screenshot can carry the stick down the hill.
                    if(stage=="stride-next")fingers.move(2 to (x to y))
                    frames[stage] = checkNotNull(ui.takeScreenshot())
                    report("$stage heroSlot=${step.heroSlot}", step)
                    return step
                }
                val first = walking(idle, "stride")
                walking(first, "stride-next")
                fingers.up(2)
            }
            val rest = await("grounded after releasing the stick") {
                it.tick > idle.tick && it.grounded && it.heroSlot in 12..17
            }
            check(rest.x > idle.x + .24 && rest.x < idle.x + 1.0 && abs(rest.y - idle.y) < .085)
            check(rest.stone == landing.stone && rest.lumen == landing.lumen &&
                rest.earth == landing.earth && rest.moss == landing.moss)
            report("stride stopped heroSlot=${rest.heroSlot}", rest)
            for ((stage, bitmap) in frames) image(stage, bitmap)
        } finally {
            for (bitmap in frames.values) if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    fun run(field: View, floor: View, button: Button, cold: Boolean, save: () -> Unit) {
        jump = button
        test.runOnMainSync {
            fun bounds(v: View): Rect {
                val pos = IntArray(2)
                check(v.isShown && v.hasWindowFocus() && v.isEnabled)
                v.getLocationOnScreen(pos)
                return Rect(pos[0], pos[1], pos[0] + v.width, pos[1] + v.height)
            }
            area.set(bounds(field))
            area.bottom = bounds(floor).top
            hit.set(bounds(jump))
            val profile = ControlStore(context).read()
            check(!profile.mirrored && !profile.fixed && !area.isEmpty && !hit.isEmpty)
            radius = minOf(profile.sizeDp * field.resources.displayMetrics.density,
                area.width() * .14f, area.height() * .17f)
            field.setTag(R.id.vesper_prisma_proof, pose)
        }
        try {
            val start = await("grounded Tiny $seed") { it.grounded }
            check(start.nativeSeed == seed && start.lumen == initial.count(Tile.LUMEN))
            check(abs(start.x - initial.x) < .05 && abs(start.y - initial.y) < .085)
            report("field=$area jump=$hit cold=$cold")
            val end = when {
                kilnwing -> kiln(start, cold)
                nightjar -> glide(start, cold)
                else -> climb(field,start, cold)
            }
            check(start.stone == end.stone && start.lumen == end.lumen &&
                start.earth == end.earth && start.moss == end.moss)
            report("landing, unchanged stock")
            if (!cold) {
                image("landing")
                save()
                val saved = verifySlot(true)
                check(abs(saved.x - end.x) < .05 && saved.count(Tile.LUMEN) == end.lumen) {
                    "Saved x=${saved.x} Lumen=${saved.count(Tile.LUMEN)} after tick ${end.tick} x=${end.x} Lumen=${end.lumen}"
                }
                report("manual save verified")
                image("saved")
            }
            if (cold && nightjar && !kilnwing) walkFromRoost(end)
            for ((other, before) in siblings) {
                check(before.contentEquals(directory.files(other).primary.bytes))
                report("slot ${other.name.lowercase()} unchanged")
            }
        } catch (failure: Throwable) {
            report("failed $failure")
            runCatching { image("failure") }
            throw failure
        } finally {
            test.runOnMainSync { field.setTag(R.id.vesper_prisma_proof, null) }
        }
    }
}
