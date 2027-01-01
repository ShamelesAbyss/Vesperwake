// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

// DrawnPrisma is published after submitting to the Vulkan mailbox. The worker
// can still be presenting the preceding tick. Hold this checkpoint through a
// worker handoff, both staging slots and one further successful presentation.
internal class NightPresentation {
    private var epoch = 0L
    private var generation = 0L
    var start = -1L
        private set

    fun ready(matches: Boolean, proof: LongArray): Boolean {
        if (!matches || proof[0] != 1L || proof[3] <= 0L) {
            start = -1L
            return false
        }
        if (start < 0L || epoch != proof[1] || generation != proof[2] || proof[3] < start) {
            epoch = proof[1]
            generation = proof[2]
            start = proof[3]
        }
        return proof[3] - start >= 4L
    }
}

/**
 * Test APK only. Run the host test's route on the live slot. Accelerate ordinary
 * ticks in bounded batches on WorldLane, then wait for the rendered checkpoint.
 * Expedition commands go through JNI. Pause, the epilogue and Save use touches.
 * verifyReopened runs in a second instrumentation process after normal selection.
 */
internal class NightWalk(
    private val test: Instrumentation,
    private val activity: MainActivity,
    private val field: View,
    private val rot: Boolean
) {
    private val ending = if (rot) NightfallEnding.GILDED_ROT else NightfallEnding.NULLBLOOM
    private val ui = test.uiAutomation
    private val folder = File(test.targetContext.filesDir, "journey")
    private val stamp = System.currentTimeMillis()
    private val trace = File(folder, "$stamp.tsv")
    private val drawn = AtomicReference<DrawnPrisma>()
    private val itinerary = test.context.assets.open("nightfall-route.txt").bufferedReader().useLines {
        lines -> lines.filter { it.isNotBlank() && !it.startsWith('#') }.toList()
    }

    // Only WorldLane holds the active session and advances the iterator.
    private lateinit var rt: EidolithNativeRuntime
    private var sid = 0L
    private val pose = DoubleArray(3)
    private val meta = LongArray(3)
    private val grounded get() = (meta[2] and 1L) != 0L
    private val column get() = floor(pose[0]).toInt()
    private val feet get() = (pose[1] + .72).roundToInt()
    private var batch = 0
    private var cleared = 0
    private val scratch = IntArray(28)
    private data class Frame(val name: String, val tick: Long, val receipt: String, val phase: Int,
                             val bolt: Bolt? = null, val briar: Briar? = null)
    private data class Bolt(val x64: Int, val y64: Int, val hostile: Boolean)
    private data class Briar(val x64: Int, val y64: Int)
    @Volatile private var spindle: ByteArray? = null
    @Volatile private var pending: Frame? = null
    @Volatile private var done = false
    @Volatile private var failure: Throwable? = null
    @Volatile private var command = "opening"

    private fun packet(page: Int, query: Int): IntArray = IntArray(28).also {
        check(rt.waterRoad(sid, page, 0, query, it) == 0 && it[0] == query)
    }
    private fun root(page: Int) = packet(page, 0x52525431)
    private fun wild() = packet(0, 0x574c4431)
    private fun use(page: Int, verb: Int) {
        val p = root(page)
        val slot = (3..6).firstOrNull { p[it] == verb } ?: error("Missing $verb on ${p.contentToString()}")
        check(rt.waterRoad(sid, p[1], verb, slot + 3, scratch) == 1) { "Rejected $verb" }
    }
    private fun act(verb: Int) {
        val p = wild()
        val slot = when (verb) {
            p[8] -> 3
            p[9] -> 4
            p[26] -> 5
            else -> error("Missing $verb on ${p.contentToString()}")
        }
        check(verb > 0 && rt.waterRoad(sid, p[10], verb, slot, scratch) == 1) { "Rejected $verb" }
    }

    private suspend fun SequenceScope<Unit>.step(axis: Double = 0.0, jump: Boolean = false) {
        check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
        if (++batch >= 120) {
            batch = 0
            yield(Unit)
        }
    }
    private suspend fun SequenceScope<Unit>.idle(ticks: Int) {
        repeat(ticks) { step() }
    }

    private suspend fun SequenceScope<Unit>.photo(name: String, briar: Briar? = null) {
        val p = wild()
        val k = root(5)
        val c = root(6)
        val tools = IntArray(4)
        check(rt.worldMineralState(tools))
        check(k[7] > 0 && k[11] == 80)
        if (name == "home" || name == "homecoming" || name == "reopened") {
            check(column == 238 && c[17] == 1 && c[18] == 238 && c[19] == -20 && c[27] == 1)
        }
        when (name) {
            "home" -> check(k[8] == 14 && k[17] == 0 && tools[0] == 0)
            "copper" -> check(k[21] == 13 && tools[0] == 2)
            "iron", "homecoming", "reopened" -> check(k[21] == 15 && k[23] == 4 && tools[0] == 2)
        }
        val won = name == "homecoming" || name == "reopened" || name == "seal-10"
        if (won) check(NightfallEnding.read(p) == ending) else check(NightfallEnding.read(p) == null)
        val receipt = "checkpoint $name hp=${k[7]} wood=${k[8]} coins=${k[11]} tier=${tools[0]} " +
            "weapon=${k[21]} armor=${k[23]} camp=${c[18]},${c[19]} shape=${c[17]} " +
            "seam=${p[19]} remedy=${p[16]} action=${p[26]} " +
            "column=$column wall=${p[13]} use=${p[8]} " +
            "boss=${p[11]} phase=${p[14]} mask=${p[12]} seals=${p[23]} blight=${p[24]} ending=${NightfallEnding.read(p)}"
        pending = Frame(name, meta[0], receipt, p[14], briar = briar)
        yield(Unit)
    }

    private suspend fun SequenceScope<Unit>.walk(target: Int) {
        var stuck = 0
        repeat(13000) {
            val dx = target + .5 - pose[0]
            if (abs(dx) < .03 && grounded) return
            val old = pose[0]
            if (stuck > 12 && abs(dx) > .03 && grounded) {
                lift()
                stuck = 0
            }
            step((dx / .11).coerceIn(-1.0, 1.0), stuck > 2 && grounded)
            stuck = if (old == pose[0]) stuck + 1 else 0
        }
        error("Stuck walking to $target")
    }
    private fun lift(required: Boolean = false) {
        val v = wild()[9]
        if (v == 83 || v == 92) act(v) else check(!required) { "Lift unavailable" }
    }
    private suspend fun SequenceScope<Unit>.rise(boss: Int = 0) {
        val top = checkNotNull(rt.worldElevation(column)) - 2
        repeat(2000) {
            if (boss == 0 && pose[1] < top) return
            if (boss != 0 && wild()[11] == boss) {
                idle(4)
                return
            }
            lift()
            step()
        }
        error("Ascent failed")
    }
    private suspend fun SequenceScope<Unit>.cut(x: Int, y: Int) {
        val tile = rt.worldTile(x, y)
        check(tile in 1..4) { "No mineable tile at $x $y (tile=$tile, grounded=$grounded)" }
        repeat(32) {
            val result = rt.worldWorkMine(sid, meta[0] + 10000, x, y)
            step()
            if (rt.worldTile(x, y) == 0) return
            check(result >= 0) { "Mine $x $y returned $result" }
        }
        error("Unbroken tile at $x $y")
    }
    private suspend fun SequenceScope<Unit>.sink(to: Int) {
        repeat(200) {
            idle(14)
            if (grounded) {
                if (feet == to) return
                check(feet < to)
                cut(column, feet)
            }
        }
        error("Vein missed at $to")
    }
    private suspend fun SequenceScope<Unit>.tunnel(boss: Int) {
        repeat(350) {
            var fall = 0
            while (!grounded && fall++ < 150) step()
            check(grounded) { "No landing beneath $column for arena $boss" }
            val p = wild()
            when {
                p[11] == boss -> {
                    idle(45)
                    if (wild()[11] == boss) return
                }
                p[26] == 93 -> act(93)
                // The movement packet still describes the floor *before* an
                // edit. Advance Rust once before consuming grounded again.
                p[26] == 84 && boss == 2 -> { act(84); step() }
                p[8] == 80 -> { act(80); step() }
                else -> cut(column, feet)
            }
        }
        error("Underground arena missed")
    }
    private suspend fun SequenceScope<Unit>.make(pattern: Int) {
        var turns = 0
        while (root(5)[15] != pattern) {
            check(++turns <= root(5)[27])
            use(5, 211)
            idle(3)
        }
        use(5, 212)
        idle(6)
        if (pattern != 12) use(5, 213)
        idle(6)
    }
    // Page 96 uses every word for the current scene and skill, with no header.
    private fun flight() = IntArray(28).also {
        check(rt.waterRoad(sid, 96, 0, 0x52525431, it) == 0)
    }

    private suspend fun SequenceScope<Unit>.turnBriar(tell:IntArray) {
        check(tell[15] > 6)
        idle(tell[15]-6)
        check(rt.waterRoad(sid, wild()[10], 262, 0, scratch) == 1)
        idle(6)
        val counter=wild()
        check(counter[14]==3 && (counter[5] ushr 24 and 7)==1)
        check((flight()[24] ushr 8 and 31)==23)
        photo("perfect-parry")
        val dx=counter[2]/16.0-pose[0]
        val dy=counter[3]/16.0-pose[1]
        val d=kotlin.math.hypot(dx,dy)
        check(d>0)
        val aim=((100*dx/d).roundToInt() shl 16) or ((100*dy/d).roundToInt() and 65535)
        check(rt.waterRoad(sid,counter[10],263,aim,scratch)==1)
        check(flight()[27] and 15==7 && wild()[12]==counter[12])
        repeat(32) {
            step()
            val result=wild()
            if(result[12]<counter[12]) {
                val damage=counter[12]-result[12]
                check((result[5] ushr 11 and 4095)==damage && result[5] and (1 shl 23)!=0)
                check((flight()[27] ushr 12 and 15)>0 && result[8]!=88)
                // Six steps into the twelve-tick blossom, the tips clear the face.
                // Let real gameplay expand it while the damage is still visible.
                idle(6)
                val impact=flight()
                val bloom=impact[27]
                check(bloom and 15==7 && (bloom ushr 12 and 15) in 1..7)
                check((wild()[5] ushr 6 and 31)>0)
                photo("briar-return", Briar(impact[25], impact[26]))
                return
            }
        }
        error("No impact from the Regent reversal")
    }

    private suspend fun SequenceScope<Unit>.duel(id: Int) {
        check(wild()[11] == id)
        if (id == 7 || id == 8) {
            // Pay the posted costs on the natural ledge. Return the lamp
            // to the pack by ordinary mining before making the offering.
            val brew = if (id == 7) 97 else 98
            photo("seam")
            act(96)
            step()
            check(wild()[26] == brew)
            photo("garden")
            act(brew)
            step()
            check(wild()[16] == brew)
            photo("brewed")
            cut(189, -31)
            check(wild()[11] == id && wild()[16] == brew)
        }
        act(85)
        var warnings = 0
        var strikes = 0
        repeat(2300) {
            step()
            val p = wild()
            when (p[14]) {
                1 -> {
                    if (++warnings == 1) photo("warning-$id")
                    if (id==1 && warnings==1 && !rot) {
                        turnBriar(p)
                        strikes++
                    } else {
                        idle(16)
                        act(if (p[19] % 2 == 1) 86 else 87)
                    }
                }
                3 -> if (p[8] == 88) {
                    idle(12)
                    act(88)
                    strikes++
                }
                4 -> {
                    check(warnings > 0 && strikes > 0)
                    act(89)
                    cleared = cleared or (1 shl (id - 1))
                    check(wild()[12] == cleared)
                    // Keep the expedition's earned gear, stock and RNG intact.
                    // Only the copy spends materials on the Bell Staff.
                    if(!rot && id==2)spindle=checkNotNull(rt.worldEncode())
                    photo("seal-$id")
                    return
                }
                5 -> error("Defeated by $id")
            }
        }
        error("No victory for $id")
    }
    private fun journey(reopened: Boolean) = sequence<Unit> {
        idle(20)
        if (reopened) {
            photo("reopened")
            return@sequence
        }
        check(column == 240 && wild()[12] == 0 && root(5)[16] == 0 && root(1)[8] == 0)
        for (line in itinerary) {
            command = line
            val fields = line.split(' ')
            fun arg(i: Int = 1) = fields[i].toInt()
            when (fields[0]) {
                "wait" -> idle(arg())
                "move" -> repeat(arg(2)) { step(arg().toDouble()) }
                "root" -> use(arg(), arg(2))
                "tree" -> {
                    repeat(root(1)[19]) { use(1, 124); idle(15) }
                    idle(arg())
                    use(1, 125)
                }
                // Exercise both the straight and side entrances with the
                // same earned inventory. Return through the shaft we dug.
                "walk" -> walk(if (!rot && arg()==318) 317 else arg())
                "cut" -> { cut(arg(), arg(2)); idle(14) }
                "sink" -> sink(arg())
                "make" -> make(arg())
                "oath" -> act(if (rot) 82 else 81)
                "rise" -> rise()
                "duel" -> {
                    val boss=if (fields[1] == "oath") (if (rot) 8 else 7) else arg()
                    if (boss==10 && !rot) {
                        val before=wild()
                        check(column==317 && before[8]==84 && before[13]==1 && before[26]==85)
                        val floor=feet
                        photo("passage")
                        act(84)
                        step()
                        check(rt.worldTile(318,floor-1)==0 && rt.worldTile(318,floor-2)==0)
                        check(rt.worldTile(318,floor)==3 && wild()[12]==cleared)
                        photo("excavated")
                        walk(318)
                    }
                    duel(boss)
                    if (boss==10 && !rot) walk(317)
                }
                "lift" -> lift(required = true)
                "tunnel" -> tunnel(arg())
                "sky" -> rise(arg())
                "photo" -> photo(fields[1])
                else -> error("Unknown command $line")
            }
        }
    }.iterator()

    // Only after the original cold reopen and verified save. The touch strike
    // must have awakened the real local patrol before this driver starts.
    private fun patrol() = sequence<Unit> {
        command = "read live field strike"
        val lev = IntArray(640)
        val kit = root(5)
        check(kit[7] > 0 && kit[21] == 15 && kit[23] == 4)
        var warned = false
        var fired = false
        var guarded = false
        var reflected = false
        var hits = 0
        repeat(155) {
            step()
            val used = rt.readLeviathanFrame(lev)
            val w = wild()
            check(w[14] == 0 && NightfallEnding.read(w) == ending && column == 238)
            check(LeviathanScene.decode(lev, used, w) != null && lev[2] == 0 && lev[3] in 1..2) {
                "Missing live patrol, LEV1 used=$used header=${lev.take(8)}"
            }
            val start = 8 + lev[1]*6
            val actors = start until used step 4
            check(actors.all { (lev[it] and 65535) in 4..43 && lev[it+3] in 1..40 })
            if (hits == 0) {
                hits = lev[6]
                check(hits > 0 && (lev[3] == 1 || actors.any { lev[it+3] < 40 })) {
                    "Aimed Use failed to damage the nearby patrol"
                }
            }
            val bolts = 8 until start step 6
            val incoming = bolts.firstOrNull { (lev[it] and 255) == 7 && (lev[it] ushr 16 and 255) == 1 }
            val returned = bolts.firstOrNull { (lev[it] and 255) == 7 && (lev[it] ushr 16 and 255) == 0 }
            var bolt: Bolt? = null
            val label = when {
                !warned && actors.any { lev[it] ushr 16 == 7 } -> {
                    warned = true
                    "windup"
                }
                !fired && incoming != null && abs(lev[incoming+1]/64.0 - pose[0]) < 2.6 -> {
                    fired = true
                    bolt = Bolt(lev[incoming+1], lev[incoming+2], true)
                    "incoming"
                }
                !reflected && returned != null && lev[7] > 0 && abs(lev[returned+1]/64.0 - pose[0]) > 1.5 -> {
                    reflected = true
                    bolt = Bolt(lev[returned+1], lev[returned+2], false)
                    "returned"
                }
                reflected && lev[6] > hits -> "counterhit"
                else -> null
            }
            if (label != null) {
                val current = root(5)
                check(current[7] == kit[7] && current[11] == kit[11] && current[17] == kit[17])
                val receipt = "LEV1 $label hp=${kit[7]} weapon=${kit[21]} hits=${lev[6]} parries=${lev[7]} " +
                    "actors=${lev.slice(start until used)} projectiles=${lev.slice(8 until start)}"
                pending = Frame("patrol-$label", meta[0], receipt, 0, bolt)
                yield(Unit)
                if (label == "counterhit") {
                    check(warned && fired && guarded && reflected)
                    return@sequence
                }
            }
            if (!guarded && bolts.any { (lev[it] ushr 16 and 255) == 1 && abs(lev[it+1]/64.0 - pose[0]) < 1.3 }) {
                // Existing player guard command. No projectile, actor, pose or health injection.
                command = "guard incoming patrol shot"
                check(rt.waterRoad(sid, w[10], 262, 0, scratch) == 1)
                guarded = true
            }
        }
        error("Incomplete patrol: windup=$warned incoming=$fired guard=$guarded reflected=$reflected")
    }.iterator()

    // Instrumentation thread only below. No save manipulation or activity reset.
    private fun now() = SystemClock.uptimeMillis()
    private fun log(message: String) {
        val p = drawn.get()
        val row = "${now()}\t${p?.tick}\t${p?.x}\t${p?.y}\tnightfall\t$message"
        Log.i("NightWalk", row)
        trace.appendText("$row\n")
    }
    private fun until(label: String, timeout: Long = 10000, ok: () -> Boolean) {
        val limit = now() + timeout
        while (now() < limit) {
            failure?.let { throw it }
            if (ok()) return
            SystemClock.sleep(15)
        }
        error("Timeout waiting for $label during $command. Rendered tick ${drawn.get()?.tick}")
    }
    private fun verifyBolt(image: Bitmap, bolt: Bolt) {
        val p = checkNotNull(drawn.get())
        val pos = IntArray(2)
        var x = 0
        var y = 0
        var radius = 0
        test.runOnMainSync {
            val input = field.tag as DoubleArray
            check(input[4].toLong() == p.tick)
            val scale = input[0]
            field.getLocationOnScreen(pos)
            x = pos[0] + field.width/2 + ((bolt.x64/64.0-p.x-input[1])*scale).roundToInt()
            y = pos[1] + field.height/2 + ((bolt.y64/64.0-p.y-input[2])*scale).roundToInt()
            radius = (scale*.32).roundToInt().coerceAtLeast(4)
        }
        // Inspect actual display pixels at Rust coordinates. Allow for FX
        // pulse, surface quantisation and sRGB conversion on the emulator.
        var rim = 0
        var core = 0
        for (xx in x-radius..x+radius) for (yy in y-radius..y+radius) {
            val pixel = image.getPixel(xx, yy)
            val r = pixel ushr 16 and 255
            val g = pixel ushr 8 and 255
            val b = pixel and 255
            if (r >= 230 && g >= 223 && b >= 190) core++
            if (if (bolt.hostile) r > 185 && r-g > 65 && g > b else g > 185 && g-r > 35 && b > 150) rim++
        }
        log("Vulkan bolt $bolt screen=$x,$y radius=$radius rim=$rim core=$core")
        check(core >= 1 && rim >= 3) { "No projected projectile pixels at $x,$y" }
    }
    // Check the two opaque colors in the single tile above the marked
    // stone. The lamp, wheel, Hero and adjacent lens are outside this box.
    private fun verifyPan(image:Bitmap) {
        val area=Rect()
        test.runOnMainSync {
            val p=checkNotNull(drawn.get())
            check(p.washStage==5 && p.nativeSeed==38L)
            val input=field.tag as DoubleArray
            val pos=IntArray(2)
            field.getLocationOnScreen(pos)
            val scale=input[0]
            // Copper shell on the right bank. Check only the gem in its
            // spiral, clear of the waterline, Hero and HUD.
            val x=pos[0]+field.width/2+((-130.78125-p.x-input[1])*scale).roundToInt()
            val y=pos[1]+field.height/2+((-.34375-p.y-input[2])*scale).roundToInt()
            val h=maxOf(3,(scale*.21).roundToInt())
            area.set(x-h,y-h,x+h,y+h)
        }
        check(area.intersect(0,0,image.width,image.height))
        var jewel=0
        for(y in area.top until area.bottom)for(x in area.left until area.right) {
            val c=image.getPixel(x,y)
            if((c ushr 16 and 255) in 112..160 && (c ushr 8 and 255)>235 &&
                (c and 255) in 200..245)jewel++
        }
        log("SIL1_VISIBLE rect=$area jade=$jewel")
        check(jewel>=2)
    }
    // Require the luminous gills on the west bank in the same unscaled
    // Android frame as the whale. The old rose cap fails both regions.
    private fun verifyBellcaps(image:Bitmap) {
        val areas=Array(2){Rect()}
        test.runOnMainSync {
            val p=checkNotNull(drawn.get())
            check(p.nativeSeed==142L && p.fossilStage==2 && p.grounded)
            val input=field.tag as DoubleArray
            val pos=IntArray(2)
            field.getLocationOnScreen(pos)
            val scale=input[0]
            for(i in areas.indices) {
                val x=pos[0]+field.width/2+(-18.5-3*i-p.x-input[1])*scale
                val y=pos[1]+field.height/2+(44.0-p.y-input[2])*scale
                areas[i].set((x-1.2*scale).roundToInt(),(y-2.3*scale).roundToInt(),
                    (x+1.2*scale).roundToInt(),(y-1.4*scale).roundToInt())
            }
        }
        var count=0
        for(a in areas) {
            check(a.intersect(0,0,image.width,image.height))
            var lit=0
            for(y in a.top until a.bottom)for(x in a.left until a.right) {
                val c=image.getPixel(x,y)
                val r=c ushr 16 and 255
                val g=c ushr 8 and 255
                val b=c and 255
                if(g>=60 && b>=60 && g*5>r*7 && b*5>r*7)lit++
            }
            check(lit>=9) { "Missing bracket at $a ($lit pixels)" }
            count+=lit
        }
        log("SPORELIGHT_VISIBLE seed=142 hosts=2 gillPixels=$count east=${areas[0]} west=${areas[1]}")
    }

    private fun chorusReady(p:DrawnPrisma) = p.nativeSeed==142L && p.grounded &&
        p.heroSlot>=0 && p.choirStage==3 && abs(p.x-223.5)<.03 && abs(p.y+.72-52)<.08 &&
        p.stone==26 && p.lumen==4

    // Look in the warm game surface, not the submitted quad count. Match
    // both tones of the cap and the lower coat. The host gills alone have
    // violet highlights, so a single bright speck is never enough.
    private fun verifyMycelith(image:Bitmap):String {
        var x0=0.0
        var floor=0.0
        var unit=0.0
        test.runOnMainSync {
            val p=checkNotNull(drawn.get())
            check(p.velvetDrawn && p.mycelithFrame in 0..33 && p.nativeSeed==142L &&
                p.grounded && abs(p.x+18.4)<.04 && abs(p.y+.72-44)<.08)
            val input=field.tag as DoubleArray
            val pos=IntArray(2)
            field.getLocationOnScreen(pos)
            unit=input[0]
            x0=pos[0]+field.width*.5+(-18.5-p.x-input[1])*unit
            floor=pos[1]+field.height*.5+(44-p.y-input[2])*unit
        }
        check(unit.isFinite() && unit>0)
        val area=Rect((x0-4.18*unit).roundToInt(),(floor-1.67*unit).roundToInt(),
            (x0-1.5*unit).roundToInt(),floor.roundToInt())
        check(area.left>=0 && area.top>=0 && area.right<=image.width && area.bottom<=image.height)
        var lilac=0
        var violet=0
        var coat=0
        var centre=0L
        val split=(floor-.69*unit).roundToInt()
        for(y in area.top until split)for(x in area.left until area.right) {
            val c=image.getPixel(x,y)
            val r=c ushr 16 and 255
            val g=c ushr 8 and 255
            val b=c and 255
            if(r in 160..168 && g in 104..112 && b in 192..200) {
                lilac++
                centre+=x.toLong()
            }
            if(r in 114..122 && g in 68..76 && b in 148..156)violet++
        }
        check(lilac>=9 && violet>=5) { "Mycelith cap missing at $area ($lilac, $violet)" }
        val axis=centre.toDouble()/lilac
        for(y in split until area.bottom)for(x in area.left until area.right) {
            if(abs(x-axis)>.51*unit)continue
            val c=image.getPixel(x,y)
            val r=c ushr 16 and 255
            val g=c ushr 8 and 255
            val b=c and 255
            if(r in 72..80 && g in 54..62 && b in 62..70 ||
                r in 112..120 && g in 86..94 && b in 88..96)coat++
        }
        check(coat>=4) { "Missing Mycelith below its cap at $area" }
        return "MYCELITH_VISIBLE seed=142 cap=$lilac shade=$violet coat=$coat area=$area"
    }

    // The stained rose spans 3.70 tiles, centered 6.19 above the iron.
    // Check its cool heart and the two colors of the surrounding petals
    // separately. The lamp sockets and moving seam mark are outside both.
    private fun verifyChorus(image:Bitmap) {
        var cx=0.0
        var cy=0.0
        var scale=0.0
        test.runOnMainSync {
            val p=checkNotNull(drawn.get())
            check(chorusReady(p))
            val input=field.tag as DoubleArray
            val pos=IntArray(2)
            field.getLocationOnScreen(pos)
            scale=input[0]
            cx=pos[0]+field.width*.5+(220.5-p.x-input[1])*scale
            cy=pos[1]+field.height*.5+(45.81-p.y-input[2])*scale
        }
        val radius=1.58*scale
        val area=Rect((cx-radius).roundToInt(),(cy-radius).roundToInt(),
            (cx+radius).roundToInt(),(cy+radius).roundToInt())
        check(area.intersect(0,0,image.width,image.height))
        var pearl=0
        var brass=0
        var lilac=0
        for(y in area.top until area.bottom)for(x in area.left until area.right) {
            val dx=(x+.5-cx)/scale
            val dy=(y+.5-cy)/scale
            val d=dx*dx+dy*dy
            val c=image.getPixel(x,y)
            val r=c ushr 16 and 255
            val g=c ushr 8 and 255
            val b=c and 255
            if(d<.16 && g>=135 && b>=135 && g-r>=24 && b-r>=20)pearl++
            if(d in .49..2.49) {
                if(r>=150 && g>=96 && r-b>=55 && g-b>=20)brass++
                if(r>=128 && b>=154 && b-g>=22 && r-g>=17)lilac++
            }
        }
        log("CHR1_VISIBLE rect=$area pearl=$pearl brass=$brass lilac=$lilac")
        check(pearl>=3 && brass>=6 && lilac>=6) { "Missing Chorusglass rose at $area" }
    }

    private fun verifySun(image: Bitmap, whale:Boolean=false) {
        val area=Rect()
        test.runOnMainSync {
            val p=checkNotNull(drawn.get())
            check(p.grounded && (if(whale)p.fossilStage else p.solarStage)==2 && p.nativeSeed==142L)
            val input=field.tag as DoubleArray
            val pos=IntArray(2)
            field.getLocationOnScreen(pos)
            val scale=input[0]
            val x=pos[0]+field.width/2+(((if(whale)-9.5 else 27.5)-p.x-input[1])*scale).roundToInt()
            val y=pos[1]+field.height/2+(((if(whale)43.5 else 52.5)-p.y-input[2])*scale).roundToInt()
            val h=(scale*.5).roundToInt()
            area.set(x-h,y-h,x+h,y+h)
        }
        check(area.intersect(0,0,image.width,image.height))
        var gold=0
        var seed=0
        for(y in area.top until area.bottom)for(x in area.left until area.right) {
            val c=image.getPixel(x,y)
            val r=c ushr 16 and 255
            val g=c ushr 8 and 255
            val b=c and 255
            if(r>=222 && g in 140..218 && g-b>=59)gold++
            if(r>=225 && g>=224 && b>=181)seed++
        }
        val mark=if(whale)"WHL1" else "SUN1"
        log("${mark}_VISIBLE rect=$area gold=$gold seed=$seed")
        check(gold>=3 && seed>=3) { "Missing lit arrow at $area gold=$gold seed=$seed" }
    }

    // A live reversal pose alone cannot prove that the front pass left the
    // visor visible. Project the Hero and RRT1 hit from the same held tick.
    private fun verifyCorolla(image: Bitmap, hit: Briar) {
        val p = checkNotNull(drawn.get())
        check(p.tick == pending?.tick && p.heroSlot in 116..121)
        val pos = IntArray(2)
        var scale = 0.0
        var cx = 0.0
        var cy = 0.0
        test.runOnMainSync {
            val input = field.tag as DoubleArray
            check(input[4].toLong() == p.tick && input[0] > 0)
            field.getLocationOnScreen(pos)
            scale = input[0]
            cx = pos[0] + field.width / 2.0 - input[1] * scale
            cy = pos[1] + field.height / 2.0 - input[2] * scale
        }
        val area = Rect((cx - 1.55 * scale).roundToInt(), (cy - 1.85 * scale).roundToInt(),
            (cx + 1.55 * scale).roundToInt(), (cy + 1.85 * scale).roundToInt())
        check(Rect(0, 0, image.width, image.height).contains(area))
        val impactX = hit.x64 / 64.0 - p.x
        val impactY = hit.y64 / 64.0 - p.y
        var helmet = 0
        var dark = 0
        var covered = 0
        var teal = 0
        var bloom = 0
        for (y in area.top until area.bottom) for (x in area.left until area.right) {
            val dx = (x + .5 - cx) / scale
            val dy = (y + .5 - cy) / scale
            val pixel = image.getPixel(x, y)
            val r = pixel ushr 16 and 255
            val g = pixel ushr 8 and 255
            val b = pixel and 255
            // Keep the helmet's own warm white and cyan trim distinct.
            val mint = abs(r - 147) <= 5 && abs(g - 249) <= 5 && abs(b - 221) <= 5
            val pearl = r >= 250 && abs(g - 244) <= 5 && abs(b - 215) <= 5
            if (abs(dx) <= .26 && dy in -0.55..-0.12) {
                helmet++
                if (r <= 75 && g <= 70 && b <= 105 && b >= g + 8) dark++
                if (mint || pearl) covered++
            } else if (kotlin.math.hypot(dx - impactX, dy - impactY) in .60..1.10) {
                // The shield can supply mint alone. The deep teal cups
                // must also survive outside the face around the actual hit.
                if (abs(r - 51) <= 8 && abs(g - 141) <= 8 && abs(b - 161) <= 8) teal++
                if (mint || pearl) bloom++
            }
        }
        val counts = "helmet=$helmet dark=$dark covered=$covered teal=$teal bloom=$bloom rect=$area"
        check(helmet > 0 && dark * 6 >= helmet && covered * 10 <= helmet) { "Obscured Briar visor $counts" }
        check(teal >= 2 && bloom >= 8) { "Missing Briar petals around $hit $counts" }
        log("COROLLA_VISIBLE tick=${p.tick} heroSlot=${p.heroSlot} $counts")
    }

    // Keep only one original exposure. The elapsed time of PNG compression
    // on a software-rendered guest must not consume the shoot's Feed offer.
    private class SightlinePng {
        private var held: Pair<File, Bitmap>? = null

        fun hold(file: File, image: Bitmap) {
            check(held == null)
            held = file to image
        }

        fun flush() {
            val (file, image) = held ?: return
            held = null
            try {
                check(file.createNewFile())
                file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { image.recycle() }
        }
    }

    private fun shot(name: String, bolt: Bolt? = null, briar: Briar? = null,
                     sightline: SightlinePng? = null,
                     inspect: ((Bitmap) -> Unit)? = null) {
        SystemClock.sleep(200)
        val bitmap = checkNotNull(ui.takeScreenshot())
        var held = false
        try {
            val file = File(folder, "$stamp-nightfall-$name.png")
            if (sightline == null) {
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } else {
                sightline.hold(file, bitmap)
                held = true
            }
            // Timestamp the exposure and inspect its live layout here, never
            // against the later pause sheet or the post-payment scene.
            log("image ${file.name}")
            if (inspect != null || bolt != null || name=="hollow-sun" || name=="whalefall" || name=="siltbell" || name=="briar-return" || name=="chorusglass") {
                val pixels = if (bitmap.config == Bitmap.Config.HARDWARE)
                    checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false)) else bitmap
                try {
                    when {
                        inspect != null -> inspect(pixels)
                        name == "briar-return" -> verifyCorolla(pixels, checkNotNull(briar))
                        bolt != null -> verifyBolt(pixels, bolt)
                        name == "siltbell" -> verifyPan(pixels)
                        name == "chorusglass" -> verifyChorus(pixels)
                        else -> {
                            verifySun(pixels, name == "whalefall")
                            if (name == "whalefall") verifyBellcaps(pixels)
                        }
                    }
                } finally { if (pixels !== bitmap) pixels.recycle() }
            }
        } finally {
            if (!held) bitmap.recycle()
        }
    }
    private fun find(matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val window = ui.rootInActiveWindow ?: return null
        if (window.packageName?.toString() != test.targetContext.packageName) return null
        val nodes = java.util.ArrayDeque<AccessibilityNodeInfo>()
        nodes.add(window)
        while (nodes.isNotEmpty()) {
            val n = nodes.removeFirst()
            if (n.isVisibleToUser && matches(n)) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let(nodes::add)
        }
        return null
    }
    private fun button(name: String) = find { n ->
        n.isEnabled && n.isClickable && (name.equals(n.text?.toString(), true) ||
            name.equals(n.contentDescription?.toString(), true))
    }
    private fun tap(name: String, scroll: Boolean = false) {
        val area = Rect()
        var nextScroll = now() + 600L
        until(name) {
            val hit = button(name)
            if (hit == null && scroll && now() >= nextScroll) {
                find { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                nextScroll = now() + 500L
            }
            hit?.getBoundsInScreen(area)
            hit != null && !area.isEmpty
        }
        tapArea(name, area)
    }

    private fun tapArea(name: String, area: Rect) {
        log("tap $name $area")
        val down = now()
        for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, now(), action, area.exactCenterX(), area.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { check(ui.injectInputEvent(event, true)) } finally { event.recycle() }
        }
    }
    private fun saveAndRead() {
        tap("Pause")
        tap("Save")
        until("manual save receipt", 15000) { find { it.text?.toString() == "Saved and verified." } != null }
        log("manual save verified")
        shot("saved")
        tap(ending.title, scroll = true)
        until("epilogue") { button("Keep exploring") != null }
        log("epilogue ${ending.title}")
        shot("ending")
        tap("Keep exploring")
        until("continued play") { button("Pause") != null }
    }
    private fun validateSlot() {
        val ctx = test.targetContext
        check(ctx.getSharedPreferences("vesper_worlds_v1", 0).getString("active", null) == "ONE")
        val b = ByteBuffer.wrap(File(ctx.filesDir, "vesperwake-world-slot-1.bin").readBytes())
        check(b.int == 0x56504331 && b.getShort(6).toInt() == 4 && b.getLong(24) == 1963716225L &&
            b.get(32).toInt() == 0)
        val p = checkNotNull(drawn.get())
        check(p.profile == 0 && p.nativeSeed == 1963716225L)
        log("native + VPC1 verified seed=${p.nativeSeed} size=${p.profile} terrain=4")
    }
    private fun runPath(path: Iterator<Unit>, timeout: Long) {
        done = false
        val drive: (EidolithNativeRuntime, Long) -> Unit = { runtime, session ->
            if (!done && pending == null) {
                try {
                    if (sid == 0L) { rt = runtime; sid = session }
                    check(session > 0 && sid == session && runtime === rt)
                    if (path.hasNext()) path.next() else done = true
                } catch (t: Throwable) {
                    failure = IllegalStateException("During $command at tick ${meta[0]} ${pose.contentToString()}", t)
                    done = true
                }
            }
        }
        test.runOnMainSync { activity.driveForDebug(drive) }
        try {
            until("journey", timeout) {
                pending?.let { frame ->
                    val presented = NightPresentation()
                    val proof = LongArray(4)
                    until("render ${frame.name} tick ${frame.tick}", 15000) {
                        var ready = false
                        test.runOnMainSync {
                            val p = drawn.get()
                            val matches = p?.tick == frame.tick && p.wildlife?.get(14) == frame.phase
                            if (matches) rt.vulkanProofSnapshot(proof)
                            ready = presented.ready(matches, proof)
                        }
                        ready
                    }
                    log("Vulkan ${frame.name} epoch=${proof[1]} gen=${proof[2]} presents=${presented.start}..${proof[3]}")
                    if(frame.name=="briar-return") {
                        val p=checkNotNull(drawn.get())
                        check(p.tick==frame.tick && p.heroSlot in 116..121) {
                            "Missing reversal at ${frame.tick}, presented ${p.tick} pose ${p.heroSlot}"
                        }
                        log("SPINDLE_RETURN_PASS tick=${p.tick} heroSlot=${p.heroSlot}")
                    }
                    log(frame.receipt)
                    shot(frame.name, frame.bolt, frame.briar)
                    if(!rot && frame.name=="seal-2") {
                        val receipt=SpindleJourney.verify(test,checkNotNull(spindle))
                        log(receipt)
                        test.sendStatus(1,android.os.Bundle().apply { putString("stage",receipt) })
                        spindle=null
                    }
                    pending = null
                }
                done
            }
            failure?.let { throw it }
        } finally {
            test.runOnMainSync { activity.driveForDebug(null) }
        }
    }

    // The belt also has an icon with a Journal description. Only the
    // buttons with text in the active Pack sheet own this route.
    private fun packButton(label: String) = find {
        it.isClickable && it.isEnabled && it.text?.toString() == label
    }

    private fun scrollJournal(viewport: Rect, backward: Boolean, area: Rect?, plate: Boolean) {
        val down = now()
        val x = viewport.exactCenterX()
        // Once an edge comes into view, aim for the centre. A full swipe
        // here could alternate between two clipped halves on a short Fold.
        val distance = if (area == null || area.isEmpty) viewport.height() * .36f else {
            val density = test.targetContext.resources.displayMetrics.density
            val height = if (plate) minOf(128f * density,
                area.width().toFloat() * ThimblewickInk.H / ThimblewickInk.W) else 48f * density
            val center = if (backward) area.bottom - height / 2 else area.top + height / 2
            val slop = ViewConfiguration.get(test.targetContext).scaledTouchSlop
            minOf(viewport.height() * .58f, slop + maxOf(2f * density, abs(center - viewport.exactCenterY())))
        }
        val span = if (backward) -distance else distance
        val start = viewport.exactCenterY() + span / 2
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(down, now(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { check(ui.injectInputEvent(event, true)) } finally { event.recycle() }
        }
        send(MotionEvent.ACTION_DOWN, start)
        try {
            for (step in 1..7) {
                SystemClock.sleep(24)
                send(MotionEvent.ACTION_MOVE, start - span * step / 7)
            }
            // Stop the finger before lifting so we don't fling past the plate.
            repeat(3) {
                SystemClock.sleep(40)
                send(MotionEvent.ACTION_MOVE, start - span)
            }
        } finally { send(MotionEvent.ACTION_UP, start - span) }
    }

    private fun journalBounds(label: String, plate: Boolean = false): Rect {
        var last: Rect? = null
        var stableAt = now()
        var nextSwipe = stableAt + 550L
        var backward = false
        fun vertical(n: AccessibilityNodeInfo) = n.className == "android.widget.ScrollView"
        until(label) {
            val node = if (plate) find { it.contentDescription?.toString() == label } else packButton(label)
            val pane = if (node == null) find(::vertical)
                else generateSequence(node.parent) { it.parent }.firstOrNull(::vertical)
            val viewport = pane?.let { Rect().also(it::getBoundsInScreen) }
            val area = node?.let { Rect().also(it::getBoundsInScreen) }
            val moves = pane?.actionList.orEmpty()
            val up = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD in moves
            val down = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD in moves
            // Android can clip accessibility bounds to the visible part of
            // an ImageView. Keep both edges clear of any scrollable cutoff.
            val clippedTop = viewport != null && area != null && area.top <= viewport.top && up
            val clippedBottom = viewport != null && area != null && area.bottom >= viewport.bottom && down
            val ready = area?.takeIf {
                !it.isEmpty && !clippedTop && !clippedBottom && (viewport == null || viewport.contains(it)) &&
                    (!plate || it.width() >= 108 && it.height() >= 32)
            }
            if (last != ready) {
                last = ready
                stableAt = now()
            }
            if (ready != null) return@until now() - stableAt >= ViewConfiguration.getDoubleTapTimeout() + 35L
            if (viewport != null && !viewport.isEmpty && (up || down) &&
                now() >= nextSwipe && packButton("Close") != null) {
                if (up != down) backward = up
                else if (clippedTop != clippedBottom) backward = clippedTop
                scrollJournal(viewport, backward, area, plate)
                nextSwipe = now() + 450L
            }
            false
        }
        return checkNotNull(last)
    }

    // Start with the verified eastern cut and its saved western neighbour.
    // Open the normal journal and sample the illustration inside the actual
    // ImageView, clear of the captions and gold chrome of the sheet.
    private fun visitPotter() {
        command = "look in on Mallow after the cut"
        tap("Pack")
        until("journal navigation") {
            packButton("Close") != null && (packButton("Journal") != null || packButton("More") != null)
        }
        if (packButton("Journal") == null) {
            tapArea("More", journalBounds("More"))
            until("Pack destinations") { packButton("Back") != null }
        }
        tapArea("Journal", journalBounds("Journal"))
        until("Expedition Journal") { find { it.text?.toString() == "Expedition Journal" } != null }
        val description = "Mallow at the kiln on the west wall."
        val plate = journalBounds(description, plate = true)
        shot("thimblewick") { pixels ->
            val live = checkNotNull(find { it.contentDescription?.toString() == description })
            check(Rect().also(live::getBoundsInScreen) == plate) { "Kiln moved during capture" }
            check(Rect(0, 0, pixels.width, pixels.height).contains(plate))
            var mint = 0
            var brick = 0
            var eastBrick = 0
            var rubble = 0
            val middle = plate.centerX()
            for (y in plate.top until plate.bottom) for (x in plate.left until plate.right) {
                val c = pixels.getPixel(x, y)
                val r = c ushr 16 and 255
                val g = c ushr 8 and 255
                val b = c and 255
                val clay = r in 201..237 && g in 84..120 && b in 53..89
                if (x < middle) {
                    if (r in 133..169 && g >= 237 && b in 206..242) mint++
                    if (clay) brick++
                } else {
                    if (clay) eastBrick++
                    if (r in 164..200 && g in 101..137 && b in 96..132) rubble++
                }
            }
            check(mint >= 6 && brick >= 6) { "Missing west workshop $plate mint=$mint brick=$brick" }
            check(eastBrick == 0 && rubble >= 6) { "Stale east workshop $plate eastBrick=$eastBrick rubble=$rubble" }
            log("THIMBLEWICK_JOURNAL west=Mallow east=absent mint=$mint brick=$brick eastBrick=$eastBrick rubble=$rubble")
        }
        val paused = checkNotNull(drawn.get()).tick
        tap("Close")
        until("return from the kiln") {
            val p = drawn.get()
            button("Pause") != null && p != null && p.tick > paused && p.understoryDir == -1 &&
                p.understoryStage == 0 && p.stone == 13 && p.lumen == 0
        }
    }

    fun observeUnderstory(view: (String) -> View): String {
        startTrace()
        try {
            val garden = UnderstoryField(test, activity, field, drawn, ::log)
            garden.visit(view) { name, inspect -> shot(name, inspect = inspect) }
            tap("Pause")
            tap("Save")
            until("Understory save receipt", 15000) { find { it.text?.toString() == "Saved and verified." } != null }
            val receipt = garden.verifySaved()
            val savedTick = checkNotNull(drawn.get()).tick
            tap("Resume expedition")
            until("saved west shelf", 15000) {
                drawn.get()?.let { it.tick > savedTick && it.understoryDir == -1 && it.understoryStage == 0 &&
                    it.lumen == 0 && it.stone == 13 } == true
            }
            visitPotter()
            // The pause sheet must lead to the same live woodcut as Pack.
            tap("Pause")
            until("paused at the kiln") { button("Resume expedition") != null }
            tap("Journal", scroll = true)
            until("illustrated Journal from Pause") {
                find { it.text?.toString() == "Expedition Journal" } != null && packButton("Close") != null
            }
            val plate=journalBounds("Mallow at the kiln on the west wall.", plate = true)
            val tick=checkNotNull(drawn.get()).tick
            tap("Close")
            until("return to the western shelf from Pause") {
                drawn.get()?.let { it.tick > tick && it.understoryDir == -1 && it.understoryStage == 0 &&
                    it.lumen == 0 && it.stone == 13 && button("Pause") != null } == true
            }
            log("THIMBLEWICK_PAUSE west=Mallow plate=$plate")
            log(receipt)
            return receipt
        } finally {
            test.runOnMainSync { field.setTag(R.id.vesper_prisma_proof, null) }
        }
    }

    // A separate trace, after the original visit and its saved harvest. The
    // west receiver is spent, but the lit eastern host still owns the roof.
    // Leave the player under it. All layout changes come from screen taps.
    fun observeSightline():String {
        val exposure = SightlinePng()
        startTrace()
        try {
            fun settled(after:Long) {
                until("live west bank after tick $after",15000) {
                    val p=drawn.get() ?: return@until false
                    p.tick>=after+12 && p.nativeSeed==142L && p.grounded &&
                        abs(p.x+21.5)<=.28 && abs(p.y+.72-44)<.08 &&
                        p.moss==3 && p.lumen==1 && p.earth==16 && p.stone==8 &&
                        p.mycelithFrame in 0..33 && p.velvetDrawn && button("Pause")!=null
                }
            }
            // Both controls are on their respective first pages. During a
            // dialog transition even a full row can move by more than half
            // its height. Never scroll ahead or tap a still-moving sheet.
            fun tapSettledRow(title:String,companion:String) {
                var last:Rect?=null
                var stableAt=now()
                until("stationary $title") {
                    val node=button(title)
                    val pane=node?.let { generateSequence(it.parent) { p -> p.parent }
                        .firstOrNull { p -> p.className=="android.widget.ScrollView" } }
                    val visible=pane?.let { Rect().also(it::getBoundsInScreen) }
                    val area=node?.let { Rect().also(it::getBoundsInScreen) }
                    val ready=area?.takeIf {
                        visible!=null && visible.contains(it) && it.top>visible.top &&
                            it.bottom<visible.bottom && it.height()>=40*field.resources.displayMetrics.density &&
                            button(companion)?.windowId==node.windowId
                    }
                    if(ready!=last) {
                        last=ready
                        stableAt=now()
                    }
                    ready!=null && now()-stableAt>=ViewConfiguration.getDoubleTapTimeout()+35L
                }
                tapArea(title,checkNotNull(last))
            }
            fun change(from:String,to:String) {
                tap("Pause")
                until("paused for belt settings") { button("Resume expedition") != null }
                exposure.flush()
                tapSettledRow("HUD style","Resume expedition")
                tapSettledRow("Sightline belt  ·  $from","Apply")
                until("Sightline $to selected") { button("Sightline belt  ·  $to")!=null }
                val paused=checkNotNull(drawn.get()).tick
                tap("Apply")
                settled(paused)
            }
            settled(0)
            val start=checkNotNull(drawn.get())
            val witness=SightlineCrown(test,field,start)
            fun capture(name:String,edge:Boolean) {
                val p=checkNotNull(drawn.get())
                check(abs(start.x-p.x)<.01 && abs(start.y-p.y)<.01)
                shot("sightline-$name", sightline = exposure) { log(witness.inspect(it,edge)) }
            }
            capture("before",false)
            change("Off","On")
            try { capture("open",true) } finally { change("On","Off") }
            capture("restored",false)
            val belt = "SIGHTLINE_DRAW_PASS seed=142 receiver=-22,44 slots=8,4,8 eye=clear restored=1".also(::log)
            val feed = GillTouch(test, field, drawn, folder).verify()
            return "$belt\n$feed"
        } finally {
            // The restored view has no intervening Pause. Wait until the
            // live tap and both pearl captures finish, even on failure.
            try { exposure.flush() }
            finally { test.runOnMainSync { field.setTag(R.id.vesper_prisma_proof,null) } }
        }
    }

    // These live expeditions follow the existing bell journey on the
    // same isolated guest. No debug drive, injected pose or paused tick.
    fun observeField(bow:Boolean,whale:Boolean=false,pan:Boolean=false,wing:Boolean=false,choir:Boolean=false):String {
        startTrace()
        try {
            if(pan) {
                until("Tiny 38 stone pan",15000) {
                    drawn.get()?.let { it.nativeSeed==38L && it.washStage==5 && it.heroSlot>=0 }==true
                }
                val first=checkNotNull(drawn.get()).tick
                until("live wash",15000) {
                    val p=checkNotNull(drawn.get())
                    p.tick>=first+12 && p.washStage==5 && p.nativeSeed==38L && abs(p.x+132.5)<.12 &&
                        p.grounded && p.heroSlot in 136..137
                }
                log("FORD_DRAW_PASS seed=38 stage=5 heroSlot=${checkNotNull(drawn.get()).heroSlot}")
                shot("siltbell")
                observeWade()
                return "SIL1_DRAW_PASS seed=38 bank=-131,1 stage=5"
            }
            until("Tiny 142 field",15000) {
                drawn.get()?.let { it.nativeSeed==142L && it.grounded && it.heroSlot>=0 }==true
            }
            if(choir) {
                var first= -1L
                until("Chorusglass above the lit seam",15000) {
                    val p=checkNotNull(drawn.get())
                    if(!chorusReady(p))first= -1L
                    else if(first<0 || p.tick<first)first=p.tick
                    first>=0 && p.tick-first>=12
                }
                log("CHR1_READY seed=142 first=$first stone=26 lumen=4")
                shot("chorusglass")
                return "CHR1_DRAW_PASS seed=142 iron=220,52 lamps=218,222 stage=3"
            }
            if(wing) {
                val first=checkNotNull(drawn.get()).tick
                until("Lacewing clearing",15000) {
                    val p=checkNotNull(drawn.get())
                    p.tick>=first+12 && p.nativeSeed==142L && p.grounded && p.velvetDrawn &&
                        (!BuildConfig.MYCELITH || p.mycelithFrame in 0..33) &&
                        abs(p.x+18.4)<.04 && abs(p.y+.72-44)<.08 && p.lumen==0 && p.stone==8
                }
                val velvet="VELVETDEEP_DRAW_PASS seed=142 host=-19,44 lamp=-18,43"
                log(velvet)
                // The shell reads the instrumentation stream. Keep the measured
                // screenshot result in that stream as well as the journey log.
                val keeper=if(BuildConfig.MYCELITH) {
                    val draw="MYCELITH_DRAW_PASS seed=142 host=-19,44 lamp=-18,43"
                    log(draw)
                    var visible:String?=null
                    shot("mycelith",inspect={ visible=verifyMycelith(it) })
                    val pixels=checkNotNull(visible)
                    log(pixels)
                    "$draw\n$pixels\n"
                } else ""
                val evidence=LacewingPixels(test,field,drawn,folder,stamp)
                log(evidence.visit { log("image $it") })
                val harvest=ShearlightJourney(test,field,drawn,::log).verify()
                return "$velvet\n${keeper}$harvest\nLACEWING_DRAW_PASS seed=142 hosts=-22,-19 lamp=-18,43"
            }
            if(whale) {
                val first=checkNotNull(drawn.get()).tick
                until("light below the eye",15000) {
                    val p=checkNotNull(drawn.get())
                    p.tick>=first+12 && p.fossilStage==2 && p.grounded &&
                        abs(p.x+8.5)<.03 && abs(p.y+.72-44)<.08
                }
                shot("whalefall")
                val low=LowstepFieldJourney.verify(test,activity,field,drawn,folder,stamp) { log(it) }
                return "$low\nWHL1_DRAW_PASS seed=142 skull=-10,44 lamp=-8,43 stage=2"
            }
            if(!bow) {
                val first=checkNotNull(drawn.get()).tick
                until("charged Hollow Sun",15000) {
                    val p=checkNotNull(drawn.get())
                    p.tick>=first+12 && p.solarStage==2 && p.stone==6 && p.lumen==0 &&
                        abs(p.x-29.5)<.03 && abs(p.y+.72-53)<.08
                }
                shot("hollow-sun")
                return "SUN1_DRAW_PASS seed=142 crystal=28,53 lamp=30,52 stage=2"
            }
            val arc = observeJump()
            val area=drawWeapon()
            val before=checkNotNull(drawn.get())
            val revision=checkNotNull(before.wildlife)[10]
            val down=now()
            fun send(action:Int,drag:Float) {
                val event=MotionEvent.obtain(down,now(),action,area.exactCenterX()+area.width()*drag,
                    area.exactCenterY()-area.height()*drag*.32f,0)
                event.source=InputDevice.SOURCE_TOUCHSCREEN
                try { check(ui.injectInputEvent(event,false)) } finally { event.recycle() }
            }
            command="draw the Yew bow by touch"
            send(MotionEvent.ACTION_DOWN,0f)
            var released=-1
            try {
                send(MotionEvent.ACTION_MOVE,.38f)
                until("paid Yew recovery",8000) {
                    val p=checkNotNull(drawn.get())
                    if(p.tick>before.tick && p.heroSlot in 66..83 &&
                        p.wildlife?.get(10)?.let { it!=revision }==true) released=p.heroSlot
                    released>=0
                }
            } finally { send(MotionEvent.ACTION_UP,.38f) }
            log("paid Yew bow heroSlot=$released")
            // The compositor may have presented a later tick by capture time.
            shot("bow-return")
            until("weapon settles",10000) {
                val p=checkNotNull(drawn.get())
                p.tick>before.tick+12 && p.heroSlot !in 66..83
            }
            val guard = observeGuard()
            val wind = WindrunnerField(test, field, drawn).verify(File(folder, "$stamp-nightfall-windrunner.png"), ::log)
            log(wind)
            return "$arc\n$guard\n$wind\nFLETCHING_DRAW_PASS seed=142 heroSlot=$released settled=1"
        } finally {
            test.runOnMainSync { field.setTag(R.id.vesper_prisma_proof,null) }
        }
    }

    // The water is released by a real cut and remains stable at this bank.
    // Press the floating move stick, walk west, then let go. Require two
    // different moving poses on different ticks. Do not assume every tick
    // reaches the screen on the software Vulkan device.
    private fun observeWade() {
        val loc=IntArray(2)
        val area=Rect()
        test.runOnMainSync {
            field.getLocationOnScreen(loc)
            area.set(loc[0],loc[1],loc[0]+field.width,loc[1]+field.height)
        }
        check(!area.isEmpty)
        val start=checkNotNull(drawn.get())
        val down=now()
        fun send(action:Int,x:Float) {
            val touch=MotionEvent.obtain(down,now(),action,area.left+area.width()*x,
                area.top+area.height()*.76f,0)
            touch.source=InputDevice.SOURCE_TOUCHSCREEN
            try { check(ui.injectInputEvent(touch,false)) } finally { touch.recycle() }
        }
        var first:DrawnPrisma?=null
        var second:DrawnPrisma?=null
        // A half-throw on the default move stick keeps this a walk.
        // Full travel can carry the Hero clear of the water before the
        // software compositor presents a second step.
        val size=com.shamelessabyss.vesperwake.core.ControlProfile().sizeDp
        val radius=minOf(size*field.resources.displayMetrics.density,area.width()*.14f,area.height()*.17f)
        val west=.20f-.49f*radius/area.width()
        send(MotionEvent.ACTION_DOWN,.20f)
        try {
            send(MotionEvent.ACTION_MOVE,west)
            until("west through the stone pan",8000) {
                val p=checkNotNull(drawn.get())
                if(p.nativeSeed!=38L || !p.grounded || p.x>=start.x || p.heroSlot !in 128..135)
                    return@until false
                val a=first
                if(a==null)first=p
                else if(a.tick<p.tick && a.x>p.x && a.heroSlot!=p.heroSlot)second=p
                second!=null
            }
        } finally { send(MotionEvent.ACTION_UP,west) }
        val a=checkNotNull(first)
        val b=checkNotNull(second)
        until("balance after wading") {
            val p=checkNotNull(drawn.get())
            p.tick>b.tick && p.nativeSeed==38L && p.grounded && p.heroSlot in 136..137 && p.x<=b.x
        }
        log("FORD_WALK_PASS seed=38 first="+a.heroSlot+" next="+b.heroSlot+" rest=1")
    }

    // A paid Yew shot has woken the patrol. This is the ordinary Guard
    // button, not a change of equipment. The two-handed bow stays drawn.
    private fun observeGuard(): String {
        command = "guard after the Yew shot"
        var readyAt = 0L
        for (attempt in 1..3) {
            val area = Rect()
            until("Guard button and standing archer") {
                val p = drawn.get()
                if (p == null || p.tick < readyAt || !GuardRun.standing(p)) return@until false
                val hit = button("Guard") ?: return@until false
                hit.getBoundsInScreen(area)
                !area.isEmpty
            }
            val start = checkNotNull(drawn.get())
            if (!GuardRun.standing(start)) continue
            val run = GuardRun(start)
            val down = now()
            for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(down, now(), action, area.exactCenterX(), area.exactCenterY(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { check(ui.injectInputEvent(event, false)) } finally { event.recycle() }
            }
            // Sample without a synchronous input wait, screenshot or disk
            // write during the short raise. A retry must start from idle
            // after the full unshielded rest, with its own witnesses.
            while (now() - down < 5000 && !run.finished) {
                run.observe(checkNotNull(drawn.get()))
                SystemClock.sleep(4)
            }
            log("Guard touch $attempt at ${start.tick} $area ${run.trace}")
            run.receipt()?.let { log(it); return it }
            readyAt = checkNotNull(drawn.get()).tick + 48
        }
        error("No two distinct stationary Guard poses and return to idle")
    }

    // Keep the ordinary camera, frame pacing and input path. Sampling the
    // existing mailbox makes no screenshot or UI-thread round trip mid-air.
    private fun observeJump(): String {
        command = "jump at the forge"
        val area = Rect()
        until("Jump and standing hero") {
            button("Jump")?.getBoundsInScreen(area)
            val p = drawn.get()
            !area.isEmpty && p != null && p.grounded && p.heroSlot in 12..17
        }
        val file = File(folder, "arcfall.tsv")
        file.writeText("jump\telapsed_ms\ttick\tseed\tx\ty\tgrounded\thero_slot\n")
        // Allow a busy software renderer to skip the six-tick landing.
        // Never join the rise of one jump to the landing of another.
        for (attempt in 1..3) {
            val arc = ArcfallRun(attempt, SystemClock.elapsedRealtime(), checkNotNull(drawn.get()))
            val down = now()
            fun touch(action: Int) {
                val event = MotionEvent.obtain(down, now(), action, area.exactCenterX(), area.exactCenterY(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { check(ui.injectInputEvent(event, false)) } finally { event.recycle() }
            }
            touch(MotionEvent.ACTION_DOWN)
            var held = true
            try {
                while (now() - down < 8000 && !arc.settled) {
                    val p = checkNotNull(drawn.get())
                    arc.observe(SystemClock.elapsedRealtime(), p)
                    if (held && !p.grounded) {
                        touch(MotionEvent.ACTION_UP)
                        held = false
                    }
                    SystemClock.sleep(4)
                }
            } finally {
                if (held) touch(MotionEvent.ACTION_UP)
                file.appendText(arc.rows.toString())
            }
            check(arc.settled && !held) { "Jump did not return to idle on attempt $attempt" }
            arc.receipt()?.let { log(it); return it }
        }
        error("No complete submitted jump in arcfall.tsv")
    }

    private fun drawWeapon():Rect {
        command = "draw weapon in Gear"
        tap("Pack")
        tap("Gear")
        tap("Draw weapon")
        val area = Rect()
        val resume = checkNotNull(drawn.get()).tick
        until("drawn weapon and resumed field") {
            val p = drawn.get()
            button("Use")?.getBoundsInScreen(area)
            p != null && p.tick >= resume + 3 && p.mineMode && p.weaponDrawn && !area.isEmpty
        }
        return area
    }

    private fun fieldCombat() {
        command = "study the worn Hook halberd"
        tap("Pack")
        tap("Gear")
        val receipt = FieldnotesJourney.verify(test, activity, rt, sid)
        val paused = checkNotNull(drawn.get()).tick
        tap("Close")
        until("return from Fieldnotes") {
            button("Pause") != null && (drawn.get()?.tick ?: 0) > paused
        }
        reportStage(receipt)
        val area=drawWeapon()
        val before = checkNotNull(drawn.get())
        log("drag Use $area from home tick=${before.tick}")
        val revision = checkNotNull(before.wildlife)[10]
        val down = now()
        fun send(action: Int, dx: Float, dy: Float) {
            val event = MotionEvent.obtain(down, now(), action,
                area.exactCenterX()+area.width()*dx, area.exactCenterY()+area.height()*dy, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { check(ui.injectInputEvent(event, false)) } finally { event.recycle() }
        }
        command = "aim field polearm at east patrol"
        send(MotionEvent.ACTION_DOWN, 0f, 0f)
        try {
            send(MotionEvent.ACTION_MOVE, .38f, -.12f)
            until("touch strike acknowledgement", 5000) {
                val p = drawn.get()
                p != null && p.tick > before.tick && p.wildlife?.get(10)?.let { it != revision } == true
            }
        } finally { send(MotionEvent.ACTION_UP, .38f, -.12f) }
        runPath(patrol(), 60000)
        val after = checkNotNull(drawn.get())
        check(after.moss == before.moss && after.earth == before.earth &&
            after.stone == before.stone && after.lumen == before.lumen)
        tap("Pack")
        tap("Gear")
        tap("Sheathe")
        until("sheathed on field") { button("Pause") != null }
        validateSlot()
        log("field combat complete using equipped polearm, inventory unchanged")
    }

    // The evidence reader treats the first row as a header. Initialize
    // the file before any image can become the first event, on every route.
    private fun startTrace() {
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT &&
            test.targetContext.packageName == "com.shamelessabyss.vesperwake.qa.river")
        folder.mkdirs()
        trace.writeText("uptime_ms\ttick\tx\ty\tleg\tevent\n")
        test.runOnMainSync { field.setTag(R.id.vesper_prisma_proof, drawn) }
    }

    // Keep one six-column row and one instrumentation status per result.
    // The on-device TSV and the host reopen log are both release evidence.
    private fun reportStage(message:String) {
        for(line in message.lines()) {
            check(line.isNotBlank() && '\t' !in line)
            log(line)
            test.sendStatus(1, android.os.Bundle().apply { putString("stage", line) })
        }
    }

    private fun rideAfterReturn() {
        val before=checkNotNull(drawn.get())
        check(before.heroSlot !in 278..293)
        tap("Mount")
        until("saddle after claiming the Regent",12000) {
            val p=drawn.get()
            p!=null && p.tick>before.tick && p.grounded && p.heroSlot in 278..281
        }
        val mounted=checkNotNull(drawn.get())
        shot("bridle")
        tap("Mount")
        until("both boots back on the floor",12000) {
            val p=drawn.get()
            p!=null && p.tick>mounted.tick && p.grounded && p.heroSlot in 0..277
        }
        val after=checkNotNull(drawn.get())
        check(after.moss==before.moss && after.earth==before.earth &&
            after.stone==before.stone && after.lumen==before.lumen)
        reportStage("BRIDLE_DRAW_PASS tick="+mounted.tick+" slot="+mounted.heroSlot+" dismount=1 stock=unchanged")
        validateSlot()
    }

    private fun play(reopened: Boolean) {
        startTrace()
        try {
            until("live continental frame", 30000) { (drawn.get()?.profile ?: -1) >= 0 }
            validateSlot()
            log("start ending=$ending reopened=$reopened accelerated JNI commands, touch save")
            runPath(journey(reopened), 360000)
            val tick = checkNotNull(drawn.get()).tick
            until("normal gameplay") { (drawn.get()?.tick ?: 0) >= tick + 2 }
            check(NightfallEnding.read(drawn.get()?.wildlife) == ending)
            saveAndRead()
            if (reopened && !rot) {
                fieldCombat()
                rideAfterReturn()
                reportStage(BridleJourney.verify(test))
            }
            log("complete ending=$ending reopened=$reopened")
        } catch (t: Throwable) {
            log("failed $command $t cause=${t.cause}")
            throw t
        } finally {
            test.runOnMainSync { field.setTag(R.id.vesper_prisma_proof, null) }
        }
    }
    fun run() = play(false)
    fun verifyReopened() = play(true)
}
