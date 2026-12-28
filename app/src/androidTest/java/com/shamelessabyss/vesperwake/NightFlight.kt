// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.Button
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.WorldSlots
import java.io.DataInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** Disposable River guest only. JNI earns both checkpoints. From the chapel
 * or roost onward, use the focused window, live cues and presented Vulkan poses. */
internal class NightFlight(private val test: Instrumentation, private val nightjar: Boolean) {
    private val context = test.targetContext
    private val folder = File(context.filesDir, "journey")
    private val name = if (nightjar) "nightjar" else "reliquary"
    private val log = File(folder, "$name.tsv")
    private val pose = AtomicReference<DrawnPrisma>()
    private val slot = if (nightjar) WorldSlot.TWO else WorldSlot.ONE
    private val seed = if (nightjar) 21L else 142L
    private var sibling: ByteArray? = null
    private lateinit var initial: Sandbox
    private val directory = SlotDirectory(context.filesDir.toPath())
    private val prefs = expeditionPreferences(context)
    private val ui = test.uiAutomation
    private val area = Rect()
    private val hit = Rect()
    private var radius = 0f
    private lateinit var jump: Button

    private fun report(event: String) {
        val p = pose.get()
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
            sibling = checkNotNull(directory.files(WorldSlot.ONE).primary.bytes)
            check(directory.open(WorldSlot.ONE).let { it.mayAutosave && it.seed == 142L })
        }
        val strike = File(context.filesDir, "river-swoop.bin")
        if (cold) {
            check(log.isFile && log.readText().contains("manual save verified"))
            initial = verifySlot(true)
            return if (nightjar) HighboughJourney.restoreSwoop(test, strike.readBytes()) else ""
        }
        val previous = if (nightjar) WorldSlot.ONE else null
        check(prefs.getString("active", null) == previous?.name && !log.exists() &&
            directory.slots().all { it == previous || directory.files(it).vacant }) {
            "$name requires a disposable River installation and vacant ${slot.displayName}"
        }
        lateinit var checkpoint: ByteArray
        val native = if (nightjar) HighboughJourney.nightjar(test, afterStrike = { bytes ->
            check(strike.createNewFile())
            strike.outputStream().use { it.write(bytes); it.fd.sync() }
            check(bytes.contentEquals(strike.readBytes()))
        }) { checkpoint = it }
            else TwinLampJourney.verifyReliquary(test) { checkpoint = it }
        WorldLane.worker.submit {
            val result = directory.createContinentalWithReceipt(slot, checkpoint)
            check(result.status == WorldCreationStatus.CREATED)
            check(prefs.edit().putString("active", slot.name).commit())
        }.get(10, TimeUnit.SECONDS)
        initial = verifySlot(false)
        folder.mkdirs()
        log.writeText("uptime_ms\ttick\tx\ty\tlumen\tevent\n")
        report(if (nightjar) "JNI checkpoint seed=21 planted=-19 floor=-9"
            else "JNI checkpoint seed=142 stone=2 lamps=2 floor=76")
        return native
    }

    private fun image(stage: String, bitmap: Bitmap = checkNotNull(ui.takeScreenshot())) {
        try {
            File(folder, "$name-$stage.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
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
        error("Timed out waiting for $stage at tick ${p?.tick}, position ${p?.x},${p?.y}")
    }

    private fun shown(expected: ReliquaryCue): Boolean {
        val spoken = expected.spoken.takeIf { expected.button }
        return jump.isShown && jump.isEnabled && jump.hasWindowFocus() &&
            jump.contentDescription.toString() == "Jump" && jump.tooltipText?.toString() == (spoken ?: "Jump") &&
            (Build.VERSION.SDK_INT < 30 || jump.stateDescription?.toString() == spoken)
    }
    private fun cue(expected: ReliquaryCue): Boolean {
        var ready = false
        test.runOnMainSync { ready = shown(expected) }
        return ready
    }

    // The Android input service may hold a caller while a transaction
    // finishes. Record the presented pose and the accessible button on
    // the UI thread together, including frames while a tap is in flight.
    private inner class FlightTrace(private val ground:Double):Runnable, AutoCloseable {
        private val rise=AtomicReference<DrawnPrisma>()
        private val fold=AtomicReference<DrawnPrisma>()
        private val slow=AtomicReference<DrawnPrisma>()
        private val later=AtomicReference<DrawnPrisma>()
        private var lastTick=Long.MIN_VALUE
        private var closed=false

        init { test.runOnMainSync { jump.postOnAnimation(this) } }

        override fun run() {
            if(closed)return
            val p=pose.get()
            if(p!=null && p.tick>lastTick) {
                lastTick=p.tick
                if(!p.grounded) {
                    if(p.y<ground-.5 && shown(ReliquaryCue.GLIDE))rise.compareAndSet(null,p)
                    val rising=rise.get()
                    if(rising!=null && p.tick>rising.tick && shown(ReliquaryCue.FOLD)) {
                        fold.compareAndSet(null,p)
                        if(p.tick>=rising.tick+32 && p.y<ground-.65)slow.compareAndSet(null,p)
                        val a=slow.get()
                        if(a!=null && p.tick>=a.tick+6)later.compareAndSet(null,p)
                    }
                }
            }
            jump.postOnAnimation(this)
        }

        private fun frame(stage:String,ref:AtomicReference<DrawnPrisma>):DrawnPrisma {
            await(stage) { ref.get()!=null }
            return checkNotNull(ref.get())
        }
        fun rising()=frame("Glide offered",rise)
        fun opening()=frame("Fold offered",fold)
        fun verify() {
            val a=frame("slow fall",slow)
            val b=frame("continued slow fall",later)
            val rate=(b.y-a.y)/(b.tick-a.tick)
            check(rate>0 && rate<=.043001) { "Nightjar fall was $rate tiles/tick" }
            report("Fold held from ${a.tick} to ${b.tick} fall=$rate")
        }

        override fun close() {
            test.runOnMainSync {
                closed=true
                jump.removeCallbacks(this)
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

    private fun climb(start: DrawnPrisma, cold: Boolean): DrawnPrisma {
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
        touch().use { fingers ->
            fingers.down(2, x, y)
            fun jumpContact() {
                fingers.down(9, hit.exactCenterX(), hit.exactCenterY())
                fingers.up(9)
            }
            report("grounded / stick held / tap Jump")
            FlightTrace(start.y).use { trace ->
                val begin = SystemClock.uptimeMillis()
                jumpContact()
                val rising = trace.rising()
                val gap = SystemClock.uptimeMillis() - begin
                jumpContact()
                val open = trace.opening()
                report("Glide at ${rising.tick} / second tap after ${gap}ms / Fold at ${open.tick}")
                if (!cold) {
                    fingers.move(2 to (x - radius * .50f to y))
                    await("west in flight") { it.x <= start.x - .66 && !it.grounded }
                    fingers.move(2 to (x to y))
                    report("steered west in flight")
                }
                // Take the screen while the wings are open. PNG encoding
                // and input acknowledgements do not stop the frame witness.
                image(if (cold) "return-flight" else "flight")
                trace.verify()
            }
            fingers.up(2)
        }
        val end = await("Moonfir landing") { it.grounded && cue(ReliquaryCue.NONE) }
        check(abs(end.y + .72 + 9) < .085)
        check(if (cold) abs(end.x - start.x) < .05 else end.x in -24.0..-22.0)
        return end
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
            val end = if (nightjar) glide(start, cold) else climb(start, cold)
            check(start.stone == end.stone && start.lumen == end.lumen &&
                start.earth == end.earth && start.moss == end.moss)
            report("landing, unchanged stock")
            if (!cold) {
                image("landing")
                save()
                val saved = verifySlot(true)
                check(abs(saved.x - end.x) < .05 && saved.count(Tile.LUMEN) == end.lumen)
                report("manual save verified")
                image("saved")
            }
            sibling?.let {
                check(it.contentEquals(directory.files(WorldSlot.ONE).primary.bytes))
                report("slot one unchanged")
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
