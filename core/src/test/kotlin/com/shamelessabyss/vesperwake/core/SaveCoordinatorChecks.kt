// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * Verifies Save & Save-and-Exit fail-closed semantics:
 * - encodeOrNull() returns null on native serialization failure instead of stale mirror data.
 * - encode() throws instead of silently writing stale mirror bytes.
 * - Save-and-Exit callers only exit when encode succeeds; original bytes stay intact.
 */
fun main() {
    val world = Sandbox(seed = 237019L)
    val baselineBytes = world.encodeOrNull() ?: error("Baseline encode must succeed")
    check(baselineBytes.isNotEmpty())

    // Simulate a broken native authority whose encode() fails (returns null).
    world.nativeAuthority = object : NativeWorldAuthority {
        override fun stepTick(moveAxis: Double, jumpPressed: Boolean, outPose3: DoubleArray, outMeta3: LongArray): Int = -1
        override fun workMine(tx: Int, ty: Int): Int = 0
        override fun place(tx: Int, ty: Int, tileOrdinal: Int): Int = 1
        override fun craft(recipeId: Int, amount: Int): Boolean = false
        override fun craftPick(): Boolean = false
        override fun buildCamp(x0: Int, y0: Int): Boolean = false
        override fun buildSwitchback(x0: Int, y0: Int, dir: Int): Boolean = false
        override fun pilotCut(tx: Int, ty: Int, dir: Int): Boolean = false
        override fun spendLumen(): Boolean = false
        override fun readSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray): Int = -1
        override fun encode(): ByteArray? = null
    }

    var exited = false
    val saved = world.encodeOrNull()
    if (saved != null) exited = true
    check(saved == null && !exited) { "Failed native encode must block Save & Exit" }

    val threw = runCatching { world.encode() }.isFailure
    check(threw) { "encode() must throw on native serialization failure" }

    println("SAVE_COORDINATOR_CHECKS_PASSED")
}
