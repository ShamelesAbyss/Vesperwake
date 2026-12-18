// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.content.Intent
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Real seeded render proof on a new, disposable lab Activity. Never opens gameplay. */
internal object EidolithSeededStrataReplay {
    fun verify(instrument: Instrumentation, shader: ByteArray): String {
        val workload = EidolithSeededCameraRoute.referenceLoop()
        check(workload.size == expected.size && workload.concealedLumenCells > 0)
        for (step in expected.indices) check(workload[step].expectedGridHex == expected[step].grid) {
            "Seeded route materials changed at step $step; regenerate and independently verify the oracle"
        }

        val fixture = instrument.startActivitySync(
            Intent(instrument.targetContext, EidolithStrataFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as EidolithStrataFixtureActivity
        val done = CountDownLatch(1)
        var result: Result<List<EidolithStrataFixtureActivity.Observation>>? = null
        // Only the fixture worker touches/retires the native session or direct buffer.
        var nativeFrame: ByteBuffer? = null
        var sessionOpen = false
        val provenDigests = mutableListOf<Pair<Int, String>>()
        try {
            instrument.runOnMainSync {
                fixture.begin({ pane, step, surface ->
                    val frame = nativeFrame ?: prepareRustFrame(workload).also { nativeFrame = it }
                    val crop = workload[step].origin
                    val rgba = ByteArray(32 * 32 * 4) { 0xa5.toByte() }
                    val status = if (pane == 0) {
                        EidolithStrataPresentation.present(surface, shader, rgba, frame.duplicate(), crop.left, crop.top)
                    } else {
                        if (step == 0) {
                            val open = EidolithStrataPresentation.openSession(surface, shader)
                            check(open == "Vulkan session ready") { "Seeded Vulkan route open failed: $open" }
                            sessionOpen = true
                        }
                        check(sessionOpen)
                        EidolithStrataPresentation.presentSession(rgba, frame.duplicate(), crop.left, crop.top)
                    }
                    check(status == "Vulkan atlas queued") { "Seeded Vulkan pane $pane step $step: $status" }
                    val actual = MessageDigest.getInstance("SHA-256").digest(rgba).joinToString("") {
                        (it.toInt() and 255).toString(16).padStart(2, '0')
                    }
                    check(actual == expected[step].digest) {
                        "Seeded Vulkan pane $pane step $step at $crop has incorrect RGBA8 proof: $actual"
                    }
                    if (pane == 1) provenDigests += step to actual
                    rgba // Fixture samples the consumed Android TextureView at 17 probes before advancing.
                }, { pane ->
                    if (pane == 1 && sessionOpen) {
                        EidolithStrataPresentation.closeSession()
                        sessionOpen = false
                    }
                }) { reply ->
                    result = reply
                    done.countDown()
                }
            }
            check(done.await(60, TimeUnit.SECONDS)) { "Seeded Android texture route did not complete" }
            val observations = checkNotNull(result).getOrThrow()
            check(observations.map { it.pane to it.step } == listOf(0 to 0) + expected.indices.map { 1 to it })
            check(provenDigests.map { it.first } == expected.indices.toList())
            return "EIDOLITH_ANDROID_SEEDED_ROUTE_PASS: 5 frames; 17 RGB probes each; " +
                provenDigests.joinToString(",") { it.second }
        } finally {
            instrument.runOnMainSync { fixture.finish() }
        }
    }

    private fun prepareRustFrame(workload: EidolithSeededCameraRoute.Route): ByteBuffer {
        val offset = 7
        val storage = ByteBuffer.allocateDirect(EidolithJniLab.MAX_OUTPUT_BYTES + offset)
        storage.position(offset)
        val written = EidolithJniLab.prepare(workload.newRustInput(), storage)
        check(written in 34..EidolithJniLab.MAX_OUTPUT_BYTES) { "Seeded Kotlin EDL1 rejected by Rust: $written" }
        return storage.asReadOnlyBuffer().apply { limit(offset + written) }
    }

    private data class Evidence(val grid: String, val digest: String)

    // C++ scalar RGBA8 oracle: tests/eidolith_strata.cpp <grid> | sha256sum.
    private val expected = listOf(
        Evidence("02020202020202020202020202020202", "959804a526e0bdcce83695e3926df54c734d4fb3762f619e877a09d5201f4103"),
        Evidence("02020201020202020202020202020202", "c7a80f7bb1c1e6328dbca3a4dcc9b7a9a09f359eea80ba6195d742a96a53422c"),
        Evidence("02020202020202020202020203030302", "152e0ebcce8f321752f72b2dd093f055f71e580d215cd0f6d3ed2e23b98eeab9"),
        Evidence("02020202020202020202020203030303", "26d3f5fff8017bc2adf5c589e1c086d8638d541f7f1121c2870faf1df305a59c"),
        Evidence("02020202020202020202020202020202", "959804a526e0bdcce83695e3926df54c734d4fb3762f619e877a09d5201f4103"),
    )
}
