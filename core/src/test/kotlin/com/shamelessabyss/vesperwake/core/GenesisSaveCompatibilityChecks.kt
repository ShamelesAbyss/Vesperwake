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
