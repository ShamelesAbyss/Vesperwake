// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.Biome
import com.shamelessabyss.vesperwake.core.CavernCurtain
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.StrataSlice
import com.shamelessabyss.vesperwake.core.StrataWindow
import com.shamelessabyss.vesperwake.core.Tile

/** Android bitmap Canvas with a disposable seeded world, independent of player data. */
internal fun verifyCavernCurtainCanvas() {
    val world = Sandbox.begin(8L)
    val anchor = -22
    val y = 41
    val top = y - 1
    val air = Tile.AIR
    val backdrop = 0xff141322.toInt()
    val painter = CavernCurtainPainter()

    fun seeded(first: Int, count: Int): Pair<StrataSlice, IntArray> {
        val strata = checkNotNull(StrataWindow().sample(world, first, count))
        return strata to IntArray(count * 3) { world.tile(first + it % count, top + it / count).ordinal }
    }
    val reference = seeded(anchor - 2, 5)
    val panned = seeded(anchor - 1, 4)
    check(world.tile(anchor, y - 1) == Tile.STONE && world.tile(anchor, y) == air && world.tile(anchor, y + 1) == air)
    check(CavernCurtain.style(anchor, y, reference.first.elevation(2), true, true) == 2715)

    fun strip(data: Pair<StrataSlice, IntArray>, unit: Int, biome: Biome): IntArray {
        val (strata, cells) = data
        val bitmap = Bitmap.createBitmap(strata.columns * unit, 3 * unit, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(backdrop)
            val before = canvas.saveCount
            painter.draw(canvas, cells, strata, top, 0f, 0f, unit.toFloat(), biome)
            check(canvas.saveCount == before) { "Curtain painter leaked Canvas state" }
            return IntArray(3 * unit * unit).also {
                bitmap.getPixels(it, 0, unit, (anchor - strata.first) * unit, 0, unit, 3 * unit)
            }
        } finally { bitmap.recycle() }
    }

    fun energy(argb: Int) = ((argb ushr 16) and 255) + ((argb ushr 8) and 255) + (argb and 255)
    val unit = 32
    check(strip(reference, 14, Biome.LANTERNFEN).all { it == backdrop }) { "Curtains ignored the zoom gate" }
    for (biome in Biome.entries) {
        val opaque = if (biome == Biome.LANTERNFEN) 0xff302338.toInt() else 0xff1e3440.toInt()
        val pixels = strip(reference, unit, biome)
        val changed = pixels.indices.filter { pixels[it] != backdrop }
        check(changed.size >= 24 && changed.any { it / unit == unit }) { "Curtain detached from its ceiling" }
        check(changed.all { it % unit in 1 until unit - 1 && it / unit in unit until 2 * unit }) {
            "Curtain crossed its open cave cell"
        }
        check(changed.any { pixels[it] == opaque }) { "Opaque calcite body missing" }
        check(changed.any { energy(pixels[it]) >= energy(opaque) + 12 }) { "Muted lighter lip missing" }
        check(changed.all { energy(pixels[it]) < 340 }) { "Backdrop is bright enough to compete with terrain or ore" }
        check(pixels.contentEquals(strip(reference, unit, biome))) { "Cache reuse changed the bitmap" }
        check(pixels.contentEquals(strip(panned, unit, biome))) { "World-aligned camera pan changed the crop" }
        val cut = reference.second.clone()
        cut[2] = air.ordinal
        check(strip(reference.first to cut, unit, biome).all { it == backdrop }) { "Absent roof drew a mineral curtain" }
        check(pixels.contentEquals(strip(reference, unit, biome))) { "Roof change poisoned the next cached draw" }
    }
}
