// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import com.shamelessabyss.vesperwake.core.HotbarGlyph
import com.shamelessabyss.vesperwake.core.PlacementStatus
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.WorldSlots
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import org.json.JSONObject

/** Walk the ninth River guest from the western shelf. All actions from
 * here on are touchscreen input to the live, unpaused expedition. */
internal class UnderstoryField(
    private val test: Instrumentation, private val activity: MainActivity,
    private val field: View, private val drawn: AtomicReference<DrawnPrisma>,
    private val log: (String) -> Unit
) {
    private val slot = WorldSlot.numbered(9)
    private val build = AtomicReference<DrawnBuildPreview>()
    private val ui = test.uiAutomation
    private val pane = Rect()
    private val profile = ControlStore(test.targetContext).read()
    private fun frame() = checkNotNull(drawn.get())
    private fun touch() = GenesisSmoke.TouchSession { ui.injectInputEvent(it, false) }

    private fun until(label: String, ready: (DrawnPrisma) -> Boolean) {
        val stop = SystemClock.uptimeMillis() + 15000
        do {
            drawn.get()?.let { if (ready(it)) return }
            SystemClock.sleep(12)
        } while (SystemClock.uptimeMillis() < stop)
        val p = drawn.get()
        error("Understory $label at ${p?.tick} xy=${p?.x},${p?.y} stock=${p?.stone},${p?.lumen} " +
            "stage=${p?.understoryStage} dir=${p?.understoryDir} tool=${build.get()}")
    }

    private fun floor(p: DrawnPrisma) = p.nativeSeed == 142L && p.grounded &&
        abs(p.y + .72 - 17) < .08 && p.heroSlot >= 0 && p.moss == 0 && p.earth == 0

    private fun walk() {
        val radius = minOf(profile.sizeDp * field.resources.displayMetrics.density,
            pane.width() * .14f, pane.height() * .17f)
        val x = pane.left + pane.width() * .20f
        val y = pane.top + pane.height() * .76f
        val target = 42.59
        val start = frame()
        check(abs(start.x - 40.5) < .04 && !profile.fixed && !profile.mirrored)
        repeat(5) {
            val delta = target - frame().x
            if (abs(delta) < .23) {
                log("UND1_WALK from=${start.x} to=${frame().x}")
                return
            }
            touch().use { fingers ->
                fingers.down(2, x, y)
                val dir = delta.sign
                var prior = 0f
                until("walk to shaft") { p ->
                    val left = (target - p.x) * dir
                    if (left < .12) return@until true
                    val travel = if (left > .85) .57f else .32f
                    if (travel != prior) {
                        fingers.move(2 to (x + radius * travel * dir.toFloat() to y))
                        prior = travel
                    }
                    false
                }
                fingers.up(2)
            }
            val end = frame().tick
            until("release movement") { it.tick >= end + 10 && floor(it) }
        }
        error("Missed shaft center at ${frame().x}")
    }

    private fun select(button: View, material: Tile) {
        val box = Rect()
        test.runOnMainSync { check(button.isEnabled && button.getGlobalVisibleRect(box)) }
        touch().use { it.down(3, box.exactCenterX(), box.exactCenterY()); it.up(3) }
        until("equip $material") { build.get()?.material == material && it.mineMode == (material == Tile.AIR) }
    }

    private fun project(x: Double, y: Double): PointF {
        val pos = PointF()
        test.runOnMainSync {
            val a = field.tag as DoubleArray
            val p = frame()
            check(a[0] > 0)
            pos.set(pane.exactCenterX() + ((x - p.x - a[1]) * a[0]).toFloat(),
                pane.exactCenterY() + ((y - p.y - a[2]) * a[0]).toFloat())
        }
        check(pane.contains(pos.x.roundToInt(), pos.y.roundToInt()))
        return pos
    }

    // The two-tile canopy excludes the lamp, floor and the Hero. Its
    // upper fan is cold blue before light and pink above a golden vein after.
    private fun visible(image: Bitmap, state: String, direction: Int) {
        val a = project(if (direction > 0) 43.1 else 40.1, 14.16)
        val b = project(if (direction > 0) 44.9 else 41.9, 15.24)
        val area = Rect(a.x.roundToInt(), a.y.roundToInt(), b.x.roundToInt(), b.y.roundToInt())
        check(area.intersect(0, 0, image.width, image.height))
        var cool = 0
        var warm = 0
        for (y in area.top until area.bottom) for (x in area.left until area.right) {
            val c = image.getPixel(x, y)
            val r = c ushr 16 and 255
            val g = c ushr 8 and 255
            val blue = c and 255
            if (g >= 75 && blue >= 90 && g - r >= 14 && blue - r >= 18) cool++
            if (r >= 124 && r - g >= 20 && blue - g >= 6 && r - blue >= 8) warm++
        }
        log("UND1_VISIBLE state=$state dir=$direction cool=$cool warm=$warm area=$area")
        check((if (state == "lit") warm else cool) >= 8) { "Missing $state cap at $area" }
    }

    private fun presents(): LongArray {
        var report = ""
        test.runOnMainSync { report = activity.buildEidolithDiagnosticsJson() }
        val vk = JSONObject(report).getJSONObject("renderer_backend").getJSONObject("lumen")
        check(vk.getBoolean("proven_direct_vulkan") && vk.getLong("dropped_critical_quads") == 0L)
        return longArrayOf(1, vk.getLong("request_epoch"), vk.getLong("surface_generation"),
            vk.getLong("frames_presented_this_gen"))
    }

    fun visit(view: (String) -> View, shot: (String, (Bitmap) -> Unit) -> Unit) {
        check(expeditionPreferences(test.targetContext).getString("active", null) == slot.name)
        test.runOnMainSync {
            val pos = IntArray(2)
            field.getLocationOnScreen(pos)
            pane.set(pos[0], pos[1], pos[0] + field.width, pos[1] + field.height)
            field.setTag(R.id.vesper_build_target_proof, build)
        }
        fun capture(state: String, direction: Int, stone: Int, lumen: Int) {
            val stage = if (state == "lit") 1 else 0
            fun matches(p: DrawnPrisma) = floor(p) && p.x in 42.34..42.84 &&
                p.understoryStage == stage && p.understoryDir == direction &&
                p.stone == stone && p.lumen == lumen && p.miningProgress == 0f
            val guard = NightPresentation()
            var first = -1L
            until("$state canopy") { p ->
                if (!matches(p)) {
                    first = -1L
                    guard.ready(false, longArrayOf())
                } else {
                    if (first < 0) first = p.tick
                    p.tick >= first + 12 && guard.ready(true, presents())
                }
            }
            log("UND1_PRESENT state=$state first=$first stone=$stone lumen=$lumen presents=${guard.start}..${presents()[3]}")
            shot("understory-$state") { pixels ->
                check(matches(frame()))
                visible(pixels, state, direction)
            }
        }
        try {
            until("west shelf") { floor(it) && it.stone == 12 && it.lumen == 1 &&
                it.understoryStage == 0 && it.understoryDir == 1 }
            walk()
            capture("dim", 1, 12, 1)
            select(view(HotbarGlyph.LUMEN.label + ","), Tile.LUMEN)
            val lamp = project(44.5, 16.5)
            touch().use { finger ->
                finger.down(4, lamp.x, lamp.y)
                until("lamp preview") {
                    build.get()?.let { p -> p.material == Tile.LUMEN && p.stock == 1 &&
                        p.x == 44 && p.y == 16 && p.status == PlacementStatus.READY } == true
                }
                finger.up(4)
            }
            until("paid light") { it.lumen == 0 && it.stone == 12 && it.understoryStage == 1 }
            select(view(HotbarGlyph.PICK.label + ","), Tile.AIR)
            capture("lit", 1, 12, 0)

            // Hold exactly this cell. A direct touch cannot retarget the
            // floor behind it when MIN1 finishes between presentations.
            val seam = project(43.5, 17.5)
            touch().use { finger ->
                finger.down(5, seam.x, seam.y)
                until("earned stone") { it.stone == 13 && it.lumen == 0 }
                finger.up(5)
            }
            capture("cut", -1, 13, 0)
        } finally {
            test.runOnMainSync { field.setTag(R.id.vesper_build_target_proof, null) }
        }
    }

    fun verifySaved(): String {
        val home = SlotDirectory(test.targetContext.filesDir.toPath())
        val files = home.files(slot)
        val opening = WorldSlots.inspect(slot, files)
        val saved = checkNotNull(opening.world)
        check(opening.mayAutosave && saved.usesContinentalGenerator && saved.seed == 142L &&
            saved.x in 42.34..42.84 &&
            saved.count(Tile.STONE) == 13 && saved.count(Tile.LUMEN) == 0)
        // The slot mirror has the edits but cannot reconstruct native rock.
        // Inspect an independent read of the committed bytes while paused.
        val bytes = checkNotNull(files.primary.bytes)
        val rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
            fun at(x: Int, y: Int) = Tile.entries[rt.worldTile(x, y)]
            check(at(42, 13) == Tile.AIR && at(44, 16) == Tile.LUMEN && at(43, 17) == Tile.AIR &&
                at(42, 17) == Tile.STONE && at(41, 17) == Tile.STONE)
            val page = IntArray(28)
            check(rt.waterRoad(sid, 126, 0, RootsPanel.QUERY, page) == 0)
            val garden = checkNotNull(Understory.read(page))
            check(garden.x == 42 && garden.floor == 17 && garden.dir == -1 && !garden.lit)
        } finally {
            test.runOnMainSync { rt.close() }
        }
        return "UND1_DRAW_PASS seed=142 floor=42,17 lamp=44,16 cut=43,17 stone=12,13 lumen=1,0"
    }
}
