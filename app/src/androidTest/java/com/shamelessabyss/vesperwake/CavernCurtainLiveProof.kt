// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.shamelessabyss.vesperwake.core.Biome
import com.shamelessabyss.vesperwake.core.CaveLightWindow
import com.shamelessabyss.vesperwake.core.CaveStrata
import com.shamelessabyss.vesperwake.core.CavernCurtain
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Captures a real game scene from an authored test position, not player traversal. */
internal fun Instrumentation.qualifyCavernCurtainScreenshot(
    previewDebug: Boolean,
    launchAndFocus: () -> Activity,
    checkpoint: (String) -> Unit,
) {
    fun prop(key: String) = ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand("getprop $key"))
        .bufferedReader().use { it.readText().trim() }
    check(Build.VERSION.SDK_INT >= 29 && previewDebug && targetContext.packageName == "com.shamelessabyss.vesperwake.preview.genesis" &&
        (prop("ro.kernel.qemu") == "1" || prop("ro.boot.qemu") == "1")) {
        "Curtain screenshot needs isolated Genesis DEBUG on a disposable QEMU emulator"
    }
    val folder = targetContext.filesDir
    val prefs = targetContext.getSharedPreferences("vesper_worlds_v1", 0)
    val output = File(folder, "eidolith-calcite-lanternfen.png").toPath()
    check(!prefs.contains("active") && !Files.exists(output) &&
        checkNotNull(folder.list()).none { name -> WorldSlot.entries.any { name.startsWith(it.basename) } }) {
        "Curtain screenshot needs unused preview storage"
    }

    val bytes = Sandbox.begin(0L).encode()
    val binary = ByteBuffer.wrap(bytes)
    check(binary.getInt(4) == 3 && binary.getInt(57) == 0)
    binary.putDouble(16, -74.5).putDouble(24, 28.27)
    binary.putInt(bytes.size - 4, CRC32().apply { update(bytes, 0, bytes.size - 4) }.value.toInt())
    val world = Sandbox.decode(bytes)
    val ax = -75
    val ay = 26
    check(world.tile(ax, ay - 1) == Tile.STONE && world.tile(ax, ay) == Tile.AIR)
    check(CavernCurtain.style(ax, ay, world.groundElevation(ax), true, true) == 4032)
    check(ay - world.groundElevation(ax) in CaveStrata.depth(2) until CaveStrata.depth(3))
    repeat(120) {
        world.tick()
        check(world.x == -74.5 && world.y in 28.27..28.29 && world.isGrounded)
    }
    val light = CaveLightWindow(placedOnly = true).sample(world, ax - 3, ay - 3, 7, 7)
    val glow = light.at(ax, ay)
    val high = maxOf(glow, light.at(ax - 1, ay), light.at(ax + 1, ay), light.at(ax, ay - 1), light.at(ax, ay + 1))
    check(glow == 2 && high == 3) { "Lantern witness changed: cell $glow, halo $high" }
    val shadow = (210 * (1 - high / 8f)).toInt()
    fun blend(base: Int, ink: Int, alpha: Int) = (16 downTo 0 step 8).fold(0xff000000.toInt()) { rgb, shift ->
        val dst = (base ushr shift) and 255
        val src = (ink ushr shift) and 255
        rgb or (((dst * (255 - alpha) + src * alpha + 127) / 255) shl shift)
    }
    fun finishRgb(base: Int) = blend(blend(base, 0x9b5ce9, glow * 17), 0x0b0918, shadow)
    val cleanRgb = finishRgb(CaveStrata.color(Biome.LANTERNFEN, 2))
    val bodyRgb = finishRgb(0xff302338.toInt())
    fun channels(a: Int, b: Int) = (16 downTo 0 step 8).map { abs(((a ushr it) and 255) - ((b ushr it) and 255)) }
    check(channels(cleanRgb, bodyRgb).sum() >= 16)
    Files.write(File(folder, WorldSlot.TWO.basename).toPath(), bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
    check(prefs.edit().putString("active", WorldSlot.TWO.name).commit())

    val sensor = AtomicReference<CavePixelFrame>()
    fun suitable(f: CavePixelFrame) = abs(f.centerX + 74.5) < .012 && abs(f.centerY - 28.279) < .026 && f.unit >= 24f
    CaveFrameProbe.attach(sensor)
    try {
        val activity=launchAndFocus()
        var chosen: CavePixelFrame? = null
        for (attempt in 0 until 60) {
            val f = sensor.get()
            if (f != null && suitable(f)) { chosen = f; break }
            SystemClock.sleep(80)
        }
        checkNotNull(chosen) { "No stable focused Genesis cave frame at >=24 px/tile" }
        // The draw probe observes CPU inputs; a committed Android frame is a
        // separate gate before sampling a screenshot of the focused window.
        val committed=CountDownLatch(1)
        val presentation=Runnable { committed.countDown() }
        val decor=activity.window.decorView
        runOnMainSync {
            check(activity.hasWindowFocus() && decor.isAttachedToWindow && decor.isHardwareAccelerated)
            decor.viewTreeObserver.registerFrameCommitCallback(presentation)
            decor.postInvalidateOnAnimation()
        }
        try {
            check(committed.await(3,TimeUnit.SECONDS)) { "No hardware frame committed before calcite capture" }
        } finally {
            runOnMainSync {
                val observer=decor.viewTreeObserver
                if(observer.isAlive) observer.unregisterFrameCommitCallback(presentation)
            }
        }
        val frame=checkNotNull(sensor.get()).also { check(suitable(it) && activity.hasWindowFocus()) }
        val capture = checkNotNull(uiAutomation.takeScreenshot())
        val image = try {
            check(capture.width == 540 && capture.height == 1200) {
                "Unexpected portrait witness: ${capture.width}×${capture.height}"
            }
            val srgb = IntArray(capture.width * capture.height)
            // Bitmap#getPixels returns non-premultiplied sRGB colors. The
            // same normalized bitmap is checked and encoded without metadata.
            capture.getPixels(srgb, 0, capture.width, 0, 0, capture.width, capture.height)
            Bitmap.createBitmap(srgb, capture.width, capture.height, Bitmap.Config.ARGB_8888)
        } finally { capture.recycle() }
        try {
            val after = checkNotNull(sensor.get())
            check(suitable(after) && frame.unit == after.unit && frame.midX == after.midX && frame.midY == after.midY &&
                frame.originX == after.originX && frame.originY == after.originY &&
                abs(frame.centerX - after.centerX) < .005 && abs(frame.centerY - after.centerY) < .005) {
                "View geometry changed across screenshot"
            }
            val sx = frame.originX + frame.midX + (ax - frame.centerX) * frame.unit
            val sy = frame.originY + frame.midY + (ay - frame.centerY) * frame.unit
            fun region(left: Double, top: Double, right: Double, bottom: Double, accepts: (Int) -> Boolean): Pair<Int, Int> {
                val x0 = ceil(sx + left * frame.unit).toInt()
                val x1 = floor(sx + right * frame.unit).toInt()
                val y0 = ceil(sy + top * frame.unit).toInt()
                val y1 = floor(sy + bottom * frame.unit).toInt()
                check(x0 in 0..x1 && x1 < image.width && y0 in 0..y1 && y1 < image.height)
                var retained = 0
                for (y in y0..y1) for (x in x0..x1) if (accepts(image.getPixel(x, y))) retained++
                return retained to ((x1 - x0 + 1) * (y1 - y0 + 1))
            }
            val cleanColors = mutableMapOf<Int, Int>()
            val bodyColors = mutableMapOf<Int, Int>()
            val clean = region(.14, .14, .29, .48) { pixel ->
                cleanColors[pixel] = (cleanColors[pixel] ?: 0) + 1
                channels(pixel, cleanRgb).all { it <= 4 }
            }
            val body = region(.48, .14, .78, .46) { pixel ->
                bodyColors[pixel] = (bodyColors[pixel] ?: 0) + 1
                val match = channels(pixel, bodyRgb)
                match.all { it <= 5 } && match.sum() + 6 <= channels(pixel, cleanRgb).sum()
            }
            fun rgb(value:Int)=(value and 0xffffff).toString(16).padStart(6, '0')
            fun strongest(colors:Map<Int,Int>)=colors.entries.sortedByDescending { it.value }.take(4)
                .joinToString(",") { "${rgb(it.key)}:${it.value}" }
            check(clean.first * 3 >= clean.second * 2 && body.first >= maxOf(6, body.second / 8)) {
                "No distinct calcite: clean=$clean expected=${rgb(cleanRgb)} observed=${strongest(cleanColors)}; " +
                    "body=$body expected=${rgb(bodyRgb)} observed=${strongest(bodyColors)}; " +
                    "origin=${frame.originX},${frame.originY} tile=${frame.unit} cell=$sx,$sy"
            }
            Files.newOutputStream(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            checkpoint("calcite-composited-seed0-x-75-y26-clean-$clean-body-$body")
        } finally { image.recycle() }
    } finally { CaveFrameProbe.detach(sensor) }
}
