package com.shamelessabyss.vesperwake.core

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Properties
import java.util.Comparator
import kotlin.math.floor

private data class FrozenExpectation(
    val size: LivingWorldDescriptor.Size,
    val seed: Long,
    val x: Double,
    val y: Double,
    val clockTicks: Long,
    val moss: Int,
    val earth: Int,
    val stone: Int,
    val lumen: Int,
    val ownsPick: Boolean,
    val mined: List<Triple<Tile, Int, Int>>,
    val placed: Triple<Tile, Int, Int>,
    val sha256: String,
)

private fun frozenExpectation(size: LivingWorldDescriptor.Size): FrozenExpectation {
    val name = size.key
    val loader = Thread.currentThread().contextClassLoader
    val properties = Properties().apply {
        checkNotNull(loader.getResourceAsStream("v002-eidolith-saves/$name.properties")) {
            "Missing $name release-writer manifest"
        }.use(::load)
    }
    fun required(key: String) = checkNotNull(properties.getProperty(key)) { "$name missing $key" }
    fun tileLocation(value: String): Triple<Tile, Int, Int> {
        val parts = value.split(':')
        check(parts.size == 3)
        return Triple(Tile.valueOf(parts[0]), parts[1].toInt(), parts[2].toInt())
    }
    val mined = required("mined").split(';').map(::tileLocation)
    check(mined.size == 8 && mined.count { it.first == Tile.MOSS } == 2 && mined.count { it.first == Tile.EARTH } == 6)
    return FrozenExpectation(
        size=size,
        seed=required("seed").toLong(),
        x=required("playerX").toDouble(),
        y=required("playerY").toDouble(),
        clockTicks=required("clockTicks").toLong(),
        moss=required("inventoryMoss").toInt(),
        earth=required("inventoryEarth").toInt(),
        stone=required("inventoryStone").toInt(),
        lumen=required("inventoryLumen").toInt(),
        ownsPick=required("ownsMossboundPick").toBooleanStrict(),
        mined=mined,
        placed=tileLocation(required("placed")),
        sha256=required("rawSha256"),
    ).also { check(required("fixtureSize") == name) }
}

private fun bytes(name: String): ByteArray {
    val loader = Thread.currentThread().contextClassLoader
    return checkNotNull(loader.getResourceAsStream("v002-eidolith-saves/$name.bin")) {
        "Missing release-produced $name fixture"
    }.use { it.readBytes() }
}

private fun assertState(world: Sandbox, expected: FrozenExpectation, canonical: ByteArray) {
    check(world.seed == expected.seed)
    check(world.x == expected.x && world.y == expected.y) { "${expected.size.key}: player position changed" }
    check(world.clockTicks == expected.clockTicks)
    check(world.count(Tile.MOSS) == expected.moss)
    check(world.count(Tile.EARTH) == expected.earth)
    check(world.count(Tile.STONE) == expected.stone)
    check(world.count(Tile.LUMEN) == expected.lumen)
    check(world.ownsMossboundPick == expected.ownsPick)
    val originalWorld = Sandbox.begin(expected.seed)
    for ((minedTile, x, y) in expected.mined) {
        check(originalWorld.tile(x, y) == minedTile) { "${expected.size.key}: provenance tile mismatch at $x,$y" }
        check(world.tile(x, y) == Tile.AIR) { "${expected.size.key}: mined $minedTile at $x,$y was not retained" }
        check(expected.size.containsCell(x, y)) { "${expected.size.key}: mined cell falls outside bounded descriptor" }
    }
    val (placedTile, placedX, placedY) = expected.placed
    check(originalWorld.tile(placedX, placedY) == Tile.AIR) { "${expected.size.key}: placement provenance cell was not open" }
    check(world.tile(placedX, placedY) == placedTile) { "${expected.size.key}: placed tile changed" }
    check(expected.size.containsCell(placedX, placedY)) { "${expected.size.key}: placed cell falls outside bounded descriptor" }
    check(expected.size.containsCell(floor(world.x).toInt(), floor(world.y).toInt())) {
        "${expected.size.key}: saved player falls outside bounded descriptor"
    }
    check(world.encode().contentEquals(canonical)) { "${expected.size.key}: current codec changed canonical v0.0.2 bytes" }
}

fun main() {
    val scratch = Files.createTempDirectory("vesperwake-v002-save-compat.")
    try {
        for (size in LivingWorldDescriptor.Size.entries) {
            val expected = frozenExpectation(size)
            val raw = bytes(size.key)
            val digest = MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) }
            check(digest == expected.sha256) { "${size.key}: release fixture digest mismatch" }

            // Seed a synthetic v0.0.2 release file; the current production SlotDirectory reads it.
            val root = Files.createDirectory(scratch.resolve(size.key))
            val directory = SlotDirectory(root)
            Files.write(root.resolve(WorldSlot.LEGACY.basename), raw)
            val legacyOpening = directory.open(WorldSlot.LEGACY)
            check(legacyOpening.state == SlotState.READY && legacyOpening.mayAutosave)
            val loaded = checkNotNull(legacyOpening.world)
            assertState(loaded, expected, raw)

            // Re-encode with the current game writer and persist through the production
            // no-replace SlotDirectory import/publish path, then reopen from disk.
            val currentBytes = loaded.encode()
            val envelope = PortableWorldSave.decode(PortableWorldSave.encode(currentBytes))
            val persisted = directory.importPortable(WorldSlot.ONE, envelope)
            check(persisted.status == PortableImportStatus.IMPORTED && persisted.seed == expected.seed)
            val reopened = SlotDirectory(root).open(WorldSlot.ONE)
            check(reopened.state == SlotState.READY && reopened.mayAutosave && reopened.seed == expected.seed)
            assertState(checkNotNull(reopened.world), expected, raw)
            check(Files.readAllBytes(root.resolve(WorldSlot.ONE.basename)).contentEquals(raw))

            // A truncated primary cannot replace the last complete backup. Production recovery
            // must open the backup read-only and leave both pieces of evidence byte-for-byte intact.
            val recoveryRoot = Files.createDirectory(scratch.resolve("${size.key}-truncated"))
            val primary = recoveryRoot.resolve(WorldSlot.ONE.basename)
            val backup = recoveryRoot.resolve(WorldSlot.ONE.basename + ".bak")
            val truncated = raw.copyOf(raw.size - 1)
            Files.write(primary, truncated)
            Files.write(backup, raw)
            val recovery = SlotDirectory(recoveryRoot).open(WorldSlot.ONE)
            check(recovery.state == SlotState.READ_ONLY && !recovery.mayAutosave)
            check(recovery.seed == expected.seed)
            assertState(checkNotNull(recovery.world), expected, raw)
            check(Files.readAllBytes(primary).contentEquals(truncated))
            check(Files.readAllBytes(backup).contentEquals(raw))
            val reopenedBackup = SlotDirectory(recoveryRoot).open(WorldSlot.ONE)
            check(reopenedBackup.state == SlotState.READ_ONLY && reopenedBackup.seed == expected.seed)
            assertState(checkNotNull(reopenedBackup.world), expected, raw)
            check(Files.readAllBytes(primary).contentEquals(truncated))
            check(Files.readAllBytes(backup).contentEquals(raw))
        }
        println("V002_EIDOLITH_SAVE_COMPATIBILITY_PASS: six release-writer fixtures, mined/placed state, inventory/equipment/player/seed, production disk publish/reopen, bounded descriptors, truncated-primary backup recovery")
    } finally {
        Files.walk(scratch).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
    }
}
