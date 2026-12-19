package com.shamelessabyss.vesperwake.core

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.MessageDigest
import kotlin.math.floor

/** Runs only in a temporary worktree pinned to the v0.0.2 release source. */
fun main(args: Array<String>) {
    require(args.size == 1) { "Expected an output directory" }
    val output = Paths.get(args[0])
    Files.createDirectories(output)
    val specs = listOf(
        "tiny" to 61201L,
        "small" to 61202L,
        "medium" to 61203L,
        "large" to 61204L,
        "huge" to 61205L,
        "titanic" to 61206L,
    )

    for ((index, spec) in specs.withIndex()) {
        val (size, seed) = spec
        val world = Sandbox.begin(seed)
        repeat(index + 1) { step ->
            world.tick(Input(moveAxis = if (step % 2 == 0) .35 else 0.0))
        }

        val mined = mutableListOf<Triple<Tile, Int, Int>>()
        fun mine(tile: Tile, quantity: Int) {
            val centerX = floor(world.x).toInt()
            val centerY = floor(world.y).toInt()
            val candidates = (centerX - 5..centerX + 5).flatMap { x ->
                (centerY - 6..centerY + 5).map { y -> x to y }
            }.sortedWith(compareBy<Pair<Int, Int>>(
                { (it.first + .5 - world.x) * (it.first + .5 - world.x) + (it.second + .5 - world.y) * (it.second + .5 - world.y) },
                { it.second }, { it.first }
            ))
            for ((x, y) in candidates) {
                if (mined.count { it.first == tile } == quantity) break
                if (world.tile(x, y) != tile) continue
                if (kotlin.math.abs(x + .5 - world.x) < .9 && y <= centerY + 1) continue
                if (world.mine(x, y)) mined += Triple(tile, x, y)
            }
            check(mined.count { it.first == tile } == quantity) {
                "$size seed $seed: could not mine $quantity $tile blocks; found ${mined.count { it.first == tile }}"
            }
        }
        mine(Tile.MOSS, 2)
        mine(Tile.EARTH, 6)
        check(world.craft(Recipe.PRESS_STONE, 2))
        check(world.craftMossboundPick())
        val placedCell = (floor(world.x).toInt() - 5..floor(world.x).toInt() + 5)
            .flatMap { x -> (floor(world.y).toInt() - 5..floor(world.y).toInt() + 2).map { y -> x to y } }
            .sortedBy { (x, y) -> (x + .5 - world.x) * (x + .5 - world.x) + (y + .5 - world.y) * (y + .5 - world.y) }
            .firstOrNull { (x, y) -> world.placementCheck(x, y, Tile.EARTH) == PlacementStatus.READY }
            ?: error("$size seed $seed: no valid bounded Earth placement cell")
        check(world.placeWithResult(placedCell.first, placedCell.second, Tile.EARTH) == PlacementResult.Placed)
        check(world.ownsMossboundPick)

        val bytes = world.encode() // The original v0.0.2 production writer.
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        Files.write(output.resolve("$size.bin"), bytes)
        val manifest = buildString {
            appendLine("fixtureSize=$size")
            appendLine("seed=${world.seed}")
            appendLine("playerX=${world.x}")
            appendLine("playerY=${world.y}")
            appendLine("clockTicks=${world.clockTicks}")
            appendLine("inventoryMoss=${world.count(Tile.MOSS)}")
            appendLine("inventoryEarth=${world.count(Tile.EARTH)}")
            appendLine("inventoryStone=${world.count(Tile.STONE)}")
            appendLine("inventoryLumen=${world.count(Tile.LUMEN)}")
            appendLine("ownsMossboundPick=${world.ownsMossboundPick}")
            appendLine("mined=${mined.joinToString(";") { "${it.first.name}:${it.second}:${it.third}" }}")
            appendLine("placed=EARTH:${placedCell.first}:${placedCell.second}")
            appendLine("rawSha256=$digest")
        }
        Files.writeString(output.resolve("$size.properties"), manifest)
    }
}
