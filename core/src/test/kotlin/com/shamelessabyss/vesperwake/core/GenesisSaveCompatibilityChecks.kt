package com.shamelessabyss.vesperwake.core

import java.util.Base64
import kotlin.math.floor

/**
 * Frozen v0.0.1 tag (1460a6a) outputs from gameplay below, generated with the old
 * core in a separate process. Using only the new encoder for fixtures would miss
 * old save incompatibilities.
 */
internal fun checkGenesisSaveCompatibility() {
    val fixtures = mapOf(
        8L to "VlNQUgAAAAMAAAAAAAAACD/nCj1wo9cKQCiNT987ZGIAAAAAAAAAAAAAAAABAAAAAAAAAAEAAAAAAAAAAwAAAAAAAAAKAAAAAAAAAAALAAAAAAAAAAAMAAAAAAAAAABCANNUBiI=",
        9L to "VlNQUgAAAAMAAAAAAAAACcACPXCj1wo+QCyNT987ZGIAAAAAAAAAAAAAAAABAAAAAAAAAAEAAAAAAAAAA/////0AAAAMAP////0AAAANAP////0AAAAOAAAAAAAAAABCAOcYrPE=",
        237019L to "VlNQUgAAAAMAAAAAAAOd28AKPXCj1wo+QCKNT987ZFcAAAAAAAAAAAAAAAABAAAAAAAAAAEAAAAAAAAAA/////wAAAAHAP////wAAAAIAP////wAAAAJAAAAAAAAAABCAEY21XI=",
    )
    for ((seed, encoded) in fixtures) {
        val fixture=Base64.getDecoder().decode(encoded)
        val restored=Sandbox.decode(fixture)
        check(restored.seed==seed && restored.clockTicks==66L)
        check(restored.count(Tile.MOSS)==1 && restored.count(Tile.STONE)==1 && restored.count(Tile.EARTH)==0)
        check(fixture.contentEquals(restored.encode())) { "Genesis save round-trip changed seed $seed" }

        val world=Sandbox.begin(seed)
        repeat(20) { world.tick() }
        val x=floor(world.x).toInt()
        val surface=(0 until 22).first { world.tile(x,it)==Tile.MOSS }
        for(y in surface..(surface+2)) {
            var outcome=MineResult.REJECTED
            repeat(world.requiredMiningTicks(world.tile(x,y))) {
                world.tick()
                outcome=world.workMine(x,y)
            }
            check(outcome==MineResult.MINED && world.tile(x,y)==Tile.AIR)
            check(restored.tile(x,y)==Tile.AIR) { "Restored edit missing at $x,$y (seed $seed)" }
        }
        check(world.craft(Recipe.PRESS_STONE))
        repeat(35) { world.tick(Input(move=1,jump=it==0,moveAxis=1.0)) }
        check(fixture.contentEquals(world.encode())) { "Genesis gameplay replay diverged for seed $seed" }
    }
    println("GENESIS_SAVE_COMPATIBILITY_PASS: 3 frozen v0.0.1 worlds, exact mining/craft/movement replay and save bytes")
}

/** Signed packed-key order is part of existing canonical VSPR bytes. */
internal fun checkCanonicalSaveJournalOrdering() {
    val world = Sandbox.begin(8L)
    val empty = world.encode()
    // This is the original tree ordering: signed X first, unsigned Y within X.
    val rows = java.util.TreeMap<Long, Tile>()
    for (x in -128..127) for (y in (-96..-81) + (32..47)) {
        val key = (x.toLong() shl 32) or (y.toLong() and 0xffffffffL)
        rows[key] = if (world.tile(x, y) == Tile.AIR) Tile.STONE else Tile.AIR
    }
    check(rows.size == Sandbox.MAX_EDITS)
    fun serialize(entries: Iterable<Map.Entry<Long, Tile>>, count: Int): ByteArray {
        val bytes = ByteArray(empty.size + 9 * count)
        val b = java.nio.ByteBuffer.wrap(bytes)
        b.put(empty, 0, 57).putInt(count)
        for ((key, value) in entries) {
            b.putInt((key shr 32).toInt()).putInt(key.toInt()).put(value.ordinal.toByte())
        }
        b.put(empty, 61, 9)
        val crc = java.util.zip.CRC32().apply { update(bytes, 0, b.position()) }
        return b.putInt(crc.value.toInt()).array()
    }
    for (slice in listOf(emptyList(), rows.entries.take(1), rows.entries.toList())) {
        val canonical = serialize(slice, slice.size)
        val reversed = serialize(slice.asReversed(), slice.size)
        check(Sandbox.decode(reversed).encode().contentEquals(canonical))
        check(Sandbox.decode(canonical).encode().contentEquals(canonical))
    }
    println("SAVE_JOURNAL_BYTE_PARITY_PASS: empty, single and 8192 mixed-coordinate edits")
}
