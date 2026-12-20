// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * GATE 1 Negative-Control Proof (runnable on POSIX JVM):
 * Verifies that when the native authority rejects an otherwise VALID mining or held-placement
 * request, the original block remains, inventory is unchanged, zero commit callbacks fire,
 * and save/reopen preserves the untouched state.
 */
fun main() {
    val world = Sandbox.begin(237019L)
    val startX = kotlin.math.floor(world.x).toInt()
    val startY = kotlin.math.floor(world.y).toInt()
    val mineY = startY + 1
    val beforeTile = world.tile(startX, mineY)
    check(beforeTile != Tile.AIR && beforeTile != Tile.BEDROCK) { "Expected minable ground under spawn" }
    val invBefore = world.count(beforeTile)
    val bytesBefore = world.encode()

    var commitEvents = 0
    world.onEditCommitted = { _, _, _ -> commitEvents++ }

    // 1. NEGATIVE CONTROL: Force native rejection on valid mining.
    world.editAuthorizer = { _, _, _, _, _ -> false }
    var mined = false
    repeat(world.requiredMiningTicks(beforeTile) + 2) {
        if (world.workMine(startX, mineY) == MineResult.MINED) mined = true
    }
    check(!mined) { "Mining MUST fail when native editAuthorizer returns false" }
    check(world.tile(startX, mineY) == beforeTile) { "Tile mutated despite native rejection!" }
    check(world.count(beforeTile) == invBefore) { "Inventory mutated despite native rejection!" }
    check(commitEvents == 0) { "Success event fired despite native rejection!" }
    val reopenedAfterRejectMine = Sandbox.decode(world.encode())
    check(reopenedAfterRejectMine.tile(startX, mineY) == beforeTile) { "Save leaked rejected mine!" }
    check(reopenedAfterRejectMine.count(beforeTile) == invBefore) { "Save leaked rejected inventory!" }

    // 2. Accept mining ONCE, then verify replay rejection.
    var authCalls = 0
    world.editAuthorizer = { _, _, _, _, _ ->
        authCalls++
        authCalls == 1 // Accept first call, reject any replay
    }
    val okMine = world.mine(startX, mineY)
    check(okMine) { "First authorized mine must succeed" }
    check(world.tile(startX, mineY) == Tile.AIR) { "Authorized mine must set tile to AIR" }
    check(world.count(beforeTile) == invBefore + 1) { "Authorized mine must increment inventory once" }
    check(commitEvents == 1) { "Authorized mine must emit exactly 1 commit event" }

    // 3. NEGATIVE CONTROL: Force native rejection on valid placement (restore startX, mineY).
    val invBeforePlace = world.count(beforeTile)
    val placeRes = world.placeWithResult(startX, mineY, beforeTile)
    check(placeRes is PlacementResult.Rejected) { "Placement MUST fail when native editAuthorizer rejects!" }
    check(world.tile(startX, mineY) == Tile.AIR) { "Placement mutated tile despite rejection!" }
    check(world.count(beforeTile) == invBeforePlace) { "Placement spent inventory despite rejection!" }
    check(commitEvents == 1) { "Rejected placement must NOT fire commit event!" }
    val reopenedAfterRejectPlace = Sandbox.decode(world.encode())
    check(reopenedAfterRejectPlace.tile(startX, mineY) == Tile.AIR) { "Save leaked rejected placement!" }
    check(reopenedAfterRejectPlace.count(beforeTile) == invBeforePlace) { "Save leaked rejected placement inventory!" }

    // 4. Authoritative motion setter must update pose without running Kotlin physics twice.
    val beforePoseX = world.x
    val beforePoseY = world.y
    val beforeTick = world.clockTicks
    world.applyAuthoritativeMotion(beforePoseX + 0.11, beforePoseY, 0.0, false, true)
    check(kotlin.math.abs((world.x - beforePoseX) - 0.11) < 1e-9) { "Authoritative motion X mismatch" }
    check(world.clockTicks == beforeTick + 1) { "Authoritative motion must advance clockTicks once" }
    check(bytesBefore.isNotEmpty())

    println("GATE1_KOTLIN_REJECTION_CHECKS_PASSED")
}
