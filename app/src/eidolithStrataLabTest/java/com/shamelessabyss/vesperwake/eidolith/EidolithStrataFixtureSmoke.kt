// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.view.Surface
import com.shamelessabyss.vesperwake.core.EidolithViewportWire
import com.shamelessabyss.vesperwake.core.OreVisibility
import com.shamelessabyss.vesperwake.core.Tile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Verify two real Rust → Vulkan → Android TextureView submissions. */
class EidolithStrataFixtureSmoke : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val reply = Bundle()
        var activity: EidolithStrataFixtureActivity? = null
        val code = try {
            val shader = targetContext.assets.open("eidolith_strata.spv").use { stream ->
                val storage = ByteArray(65_537)
                var count = 0
                while (count < storage.size) {
                    val n = stream.read(storage, count, storage.size - count)
                    if (n < 0) break
                    check(n != 0)
                    count += n
                }
                check(count in 20..65_536 && count % 4 == 0)
                storage.copyOf(count)
            }
            val fixture = startActivitySync(Intent(targetContext, EidolithStrataFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as EidolithStrataFixtureActivity
            activity = fixture
            val finished = CountDownLatch(1)
            var outcome: Result<Unit>? = null
            runOnMainSync {
                fixture.begin({ index, surface -> render(index, surface, shader) }) {
                    outcome = it
                    finished.countDown()
                }
            }
            check(finished.await(60, TimeUnit.SECONDS)) { "No matching textures consumed within 60 seconds" }
            checkNotNull(outcome).getOrThrow()
            reply.putString("stream", "\nEIDOLITH_ANDROID_RUST_STRATA_TEXTURE_PASS: " +
                "2 full RGBA8 digests; 17 RGB texture probes each; hidden=$hiddenDigest revealed=$revealedDigest\n")
            Activity.RESULT_OK
        } catch (failure: Throwable) {
            reply.putString("stream", "\nEIDOLITH_ANDROID_RUST_STRATA_TEXTURE_FAIL: ${failure.stackTraceToString()}\n")
            Activity.RESULT_CANCELED
        } finally {
            activity?.let { fixture -> runOnMainSync { fixture.finish() } }
        }
        finish(code, reply)
    }

    private fun render(index: Int, surface: Surface, shader: ByteArray): ByteArray {
        val cells = arrayOf(
            Tile.AIR, Tile.MOSS, Tile.EARTH, Tile.STONE,
            Tile.BEDROCK, Tile.LUMEN, Tile.LUMEN, Tile.LUMEN,
            Tile.MOSS, Tile.EARTH, Tile.AIR, Tile.BEDROCK,
            Tile.LUMEN, Tile.AIR, Tile.STONE, Tile.EARTH,
        )
        val tiles = IntArray(6 * 5) { Tile.AIR.ordinal }
        val ore = ByteArray(tiles.size)
        tiles[0] = Tile.LUMEN.ordinal // Outside crop; must not light the border.
        ore[0] = OreVisibility.NATURAL
        for (i in cells.indices) tiles[6 * (1 + i / 4) + 1 + i % 4] = cells[i].ordinal
        ore[2 * 6 + 2] = OreVisibility.NATURAL
        ore[2 * 6 + 3] = OreVisibility.INSTALLED
        if (index == 1) ore[2 * 6 + 4] = OreVisibility.NATURAL // Only the visibility flag differs.
        val packet = EidolithViewportWire().prepare(-10, 100, 6, 5, tiles, ore).snapshot()
        val input = ByteBuffer.allocateDirect(packet.size).put(packet).apply { flip() }
        val offset = 7
        val frame = ByteBuffer.allocateDirect(EidolithJniLab.MAX_OUTPUT_BYTES + offset).apply { position(offset) }
        val written = EidolithJniLab.prepare(input.asReadOnlyBuffer(), frame)
        check(written > 0) { "Rust JNI rejected frame: $written" }
        val view = frame.asReadOnlyBuffer().apply { limit(offset + written) }
        val proof = ByteArray(4096) { 0x5a }
        if (index == 0) {
            val truncated = view.duplicate().apply { limit(limit() - 1) }
            check(EidolithStrataPresentation.present(surface, shader, proof, truncated, -9, 101) == rejected)
            check(proof.all { it == 0x5a.toByte() })
            check(EidolithStrataPresentation.present(surface, shader, proof, view, 100, 100) == rejected)
            check(proof.all { it == 0x5a.toByte() })
        }
        val result = EidolithStrataPresentation.present(surface, shader, proof, view, -9, 101)
        check(result == "Vulkan atlas queued") { "Android Vulkan case $index: $result" }
        val digest = MessageDigest.getInstance("SHA-256").digest(proof)
            .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        check(digest == if (index == 0) hiddenDigest else revealedDigest) {
            "GPU readback for case $index differs from scalar reference: $digest"
        }
        return proof
    }

    private companion object {
        const val rejected = "Unavailable: invalid EDF1 frame or crop"
        // Full 32x32 RGBA8, generated from eidolith_strata_reference.hpp using
        // the hidden and revealed material grids in tests/eidolith_frame_strata.cpp.
        const val hiddenDigest = "f12156c9804909ee26c6c715d87a9341010c3550636f614dd7660c4a7b2cc9f9"
        const val revealedDigest = "ab330f0df8b1aa01740e90a1289e54edb2ec49a2ab949572bbfe19929d0304dc"
    }
}
