package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

/** A deliberately saturated v3 fixture; the subsequent recovery uses real game actions. */
fun checkDualCapacityRecovery() {
    val earthCountOffset = 45
    val editCountOffset = 57
    val editSize = 9
    val crcSize = 4
    val world = Sandbox.begin(8)
    repeat(20) { world.tick() }
    val column = floor(world.x).toInt()
    val moss = checkNotNull(ToolRay.trace(world.x, world.y, 0.0, 1.0, 1.0, world::tile).mine)
    check(world.tile(moss.x, moss.y) == Tile.MOSS)
    check(world.workMine(moss.x, moss.y) == MineResult.MINED)
    repeat(21) { world.tick() }
    val earth = checkNotNull(ToolRay.trace(world.x, world.y, 0.0, 1.0, 1.0, world::tile).mine)
    check(earth.x == column && world.tile(earth.x, earth.y) == Tile.EARTH)
    val overhead = floor(world.y).toInt() - 2
    check(world.tile(column, overhead) == Tile.AIR)

    val baseline = world.encode()
    val baselineBuffer = ByteBuffer.wrap(baseline)
    check(baselineBuffer.getInt(4) == 3 && baselineBuffer.getInt(editCountOffset) == 1)
    val editStart = editCountOffset + Int.SIZE_BYTES
    val tailStart = editStart + editSize
    val tailLength = baseline.size - tailStart - crcSize
    val cap = Sandbox.MAX_EDITS
    val bytes = ByteArray(baseline.size + (cap - 1) * editSize)
    val fixture = ByteBuffer.wrap(bytes)
    fixture.put(baseline, 0, editCountOffset).putInt(cap).put(baseline, editStart, editSize)
    repeat(cap - 2) { fixture.putInt(1000 + it).putInt(-80).put(Tile.STONE.ordinal.toByte()) }
    fixture.putInt(column).putInt(overhead).put(Tile.STONE.ordinal.toByte())
    fixture.put(baseline, tailStart, tailLength).putInt(earthCountOffset, cap)
    fixture.putInt(CRC32().apply { update(bytes, 0, bytes.size - crcSize) }.value.toInt())
    var game = Sandbox.decode(bytes)
    check(game.count(Tile.EARTH) == cap && game.count(Tile.STONE) == 0)

    fun assertRejected(cause: MineResult) {
        val checkpoint = game.encode()
        repeat(5) {
            check(game.workMine(earth.x, earth.y) == cause && game.miningProgress == 0)
            check(game.encode().contentEquals(checkpoint))
        }
    }

    assertRejected(MineResult.STOCK_LIMIT)
    check(BackpackCatalog.read(game).formula("press-stone")?.maxBatch == cap / 2)
    val full = game.encode()
    check(game.craft(Recipe.PRESS_STONE) && game.count(Tile.EARTH) == cap - 2 && game.count(Tile.STONE) == 1)
    val crafted = game.encode()
    check(crafted.copyOfRange(editCountOffset, full.size - crcSize)
        .contentEquals(full.copyOfRange(editCountOffset, full.size - crcSize)))
    assertRejected(MineResult.EDIT_LIMIT)

    val placed = checkNotNull(ToolRay.trace(game.x, game.y, 0.0, -1.0, 1.0, game::tile).mine)
    check(placed.x == column && placed.y == overhead)
    val stoneTicks = game.requiredMiningTicks(Tile.STONE)
    repeat(stoneTicks) { i ->
        check(game.workMine(placed.x, placed.y) == if (i == stoneTicks - 1) MineResult.MINED else MineResult.WORKING)
        game.tick()
    }
    val freed = game.encode()
    check(game.tile(column, overhead) == Tile.AIR && game.count(Tile.STONE) == 2)
    check(ByteBuffer.wrap(freed).getInt(editCountOffset) == cap - 1)
    game = Sandbox.decode(freed)
    check(game.encode().contentEquals(freed) && game.miningProgress == 0)
    repeat(5) { i ->
        check(ToolRay.trace(game.x, game.y, 0.0, 1.0, 1.0, game::tile).mine == earth)
        check(game.workMine(earth.x, earth.y) == if (i == 4) MineResult.MINED else MineResult.WORKING)
        check(game.count(Tile.EARTH) == if (i == 4) cap - 1 else cap - 2)
        game.tick()
    }
    val final = game.encode()
    check(game.tile(earth.x, earth.y) == Tile.AIR && ByteBuffer.wrap(final).getInt(editCountOffset) == cap)
    val roundTrip = Sandbox.decode(final)
    check(roundTrip.encode().contentEquals(final) && roundTrip.count(Tile.EARTH) == cap - 1 && roundTrip.count(Tile.STONE) == 2)
    println("Dual capacity: crafting frees stock only, canonical removal frees one terrain edit, and new mining takes all five ticks after reload")
}
