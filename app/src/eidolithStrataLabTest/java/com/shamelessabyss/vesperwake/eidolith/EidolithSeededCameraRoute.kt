// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import com.shamelessabyss.vesperwake.core.CaveLight
import com.shamelessabyss.vesperwake.core.EidolithViewportWire
import com.shamelessabyss.vesperwake.core.OreVisibility
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile
import java.nio.ByteBuffer
import kotlin.math.abs

/** Bounded, read-only Strata lab workload from a disposable generated world. */
internal object EidolithSeededCameraRoute {
    const val CROP_SIDE = 4 // Native Strata compute grid, not a gameplay viewport.
    const val MAX_CROPS = 64

    data class Point(val left: Int, val top: Int)

    data class Crop(val origin: Point, val expectedGridHex: String)

    class Route internal constructor(
        private val wire: ByteArray,
        private val steps: List<Crop>,
        val concealedLumenCells: Int,
    ) {
        val size: Int get() = steps.size
        operator fun get(index: Int): Crop = steps[index]

        /** Every caller gets its own read-only direct input for the Rust JNI adapter. */
        fun newRustInput(): ByteBuffer =
            ByteBuffer.allocateDirect(wire.size).put(wire).apply { flip() }.asReadOnlyBuffer()
    }

    /** Negative-x closed loop through earthen strata and a concealed natural seam. */
    fun referenceLoop(): Route = prepare(
        0xE1D0117, Point(-18, 5), 10, 10,
        listOf(Point(-16, 7), Point(-15, 7), Point(-15, 8), Point(-16, 8), Point(-16, 7)),
    )

    fun prepare(seed: Long, origin: Point, width: Int, height: Int, points: List<Point>): Route {
        require(width in CROP_SIDE..96 && height in CROP_SIDE..64)
        require(origin.left in -1_000_000..1_000_000 && origin.top in -1_000_000..1_000_000)
        require(points.size in 1..MAX_CROPS)
        val route = points.toList()
        val lastX = origin.left + width - CROP_SIDE
        val lastY = origin.top + height - CROP_SIDE
        require(route.all { it.left in origin.left..lastX && it.top in origin.top..lastY })
        require(route.zipWithNext().all { (a, b) ->
            abs(a.left - b.left) + abs(a.top - b.top) == 1
        }) { "Camera route must advance one tile per step" }

        // Sample a common halo once to keep shared cells and ore exposure stable
        // across every crop. Do not attach to an Activity, tick, or access slots.
        val world = Sandbox(seed)
        val light = CaveLight.sample(world, origin.left, origin.top, width, height, placedOnly = true)
        val tiles = IntArray(width * height)
        val ore = ByteArray(tiles.size)
        var concealed = 0
        for (index in tiles.indices) {
            val x = origin.left + index % width
            val y = origin.top + index / width
            val tile = world.tile(x, y)
            tiles[index] = tile.ordinal
            ore[index] = OreVisibility.appearance(world, light, x, y)
            if (tile == Tile.LUMEN && ore[index] == OreVisibility.HIDDEN) ++concealed
        }

        // Scalar material oracle, evaluated from the Kotlin world. Strata uses
        // equal colors for revealed/installed Lumen; hidden Lumen must be stone.
        fun packedGrid(point: Point): String = buildString(2 * CROP_SIDE * CROP_SIDE) {
            val localX = point.left - origin.left
            val localY = point.top - origin.top
            for (y in localY until localY + CROP_SIDE) for (x in localX until localX + CROP_SIDE) {
                val index = y * width + x
                val material = when (Tile.entries[tiles[index]]) {
                    Tile.AIR -> '0'
                    Tile.MOSS -> '1'
                    Tile.EARTH -> '2'
                    Tile.STONE -> '3'
                    Tile.LUMEN -> if (ore[index] == OreVisibility.HIDDEN) '3' else '4'
                    Tile.BEDROCK -> '5'
                }
                append('0').append(material)
            }
        }
        val wire = EidolithViewportWire()
            .prepare(origin.left, origin.top, width, height, tiles, ore).snapshot()
        return Route(wire, route.map { Crop(it, packedGrid(it)) }, concealed)
    }
}
