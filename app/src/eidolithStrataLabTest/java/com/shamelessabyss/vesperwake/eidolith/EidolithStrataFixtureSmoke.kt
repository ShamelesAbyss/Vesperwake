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
import com.shamelessabyss.vesperwake.verifyCaveFossilCanvas
import com.shamelessabyss.vesperwake.verifySkylineRidgeCanvas
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Verify hidden/revealed Rust → Vulkan frames and walk a camera crop around a closed loop. */
class EidolithStrataFixtureSmoke : Instrumentation() {
    private var exportTerrainRequested = false
    private var exportSmokeRequested = false
    private var terrainCopyRequested = false
    private var ahbRequested = false
    private var pacingRequested = false
    private var noReadbackRequested = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        exportTerrainRequested = arguments?.getString("eidolithAhbExportTerrain") == "true"
        exportSmokeRequested = arguments?.getString("eidolithAhbExportSmoke") == "true"
        terrainCopyRequested = arguments?.getString("eidolithTerrainCopy") == "true"
        ahbRequested = arguments?.getString("eidolithAhbWitness") == "true"
        pacingRequested = arguments?.getString("eidolithPacing") == "true"
        noReadbackRequested = arguments?.getString("eidolithNoReadback") == "true"
        start()
    }

    override fun onStart() {
        val reply = Bundle()
        if (pacingRequested || noReadbackRequested || ahbRequested || terrainCopyRequested || exportSmokeRequested || exportTerrainRequested) {
            val marker = when {
                exportTerrainRequested -> "EIDOLITH_ANDROID_AHB_EXPORT_TERRAIN_FAIL"
                exportSmokeRequested -> "EIDOLITH_ANDROID_AHB_EXPORT_FAIL"
                terrainCopyRequested -> "EIDOLITH_ANDROID_TERRAIN_COPY_FAIL"
                ahbRequested -> "EIDOLITH_ANDROID_AHB_FAIL"
                pacingRequested -> "EIDOLITH_PACING_CAPTURE_FAIL"
                else -> "EIDOLITH_NO_READBACK_FAIL"
            }
            val result = runCatching {
                check(listOf(pacingRequested, noReadbackRequested, ahbRequested, terrainCopyRequested, exportSmokeRequested, exportTerrainRequested).count { it } == 1) {
                    "Run one evidence mode per instrumentation"
                }
                when {
                    exportTerrainRequested -> verifyExportTerrain()
                    exportSmokeRequested -> verifyAndroidBufferInterop(exportSmoke = true)
                    terrainCopyRequested -> verifyAndroidBufferInterop(terrainCopy = true)
                    ahbRequested -> verifyAndroidBufferInterop()
                    pacingRequested -> EidolithPacingTraceSmoke.capture(this)
                    else -> EidolithStrataNoReadback.verify(this, loadShader())
                }
            }
            reply.putString("stream", result.fold(
                onSuccess = { "\n$it\n" },
                onFailure = { "\n$marker: ${it.stackTraceToString()}\n" },
            ))
            val qualified = result.isSuccess && (!exportSmokeRequested ||
                result.getOrNull()?.startsWith("EIDOLITH_ANDROID_AHB_EXPORT_PASS: 63 exact Vulkan-exported pixels after producer retirement") == true)
            finish(if (qualified) Activity.RESULT_OK else Activity.RESULT_CANCELED, reply)
            return
        }
        var phase = "shader"
        fun enterPhase(name: String) {
            phase = name
            sendStatus(1, Bundle().apply { putString("stage", "eidolith-strata-$name") })
        }
        var activity: EidolithStrataFixtureActivity? = null
        val code = try {
            val shader = loadShader()
            enterPhase("persistent")
            val fixture = startActivitySync(Intent(targetContext, EidolithStrataFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as EidolithStrataFixtureActivity
            activity = fixture
            val finished = CountDownLatch(1)
            var outcome: Result<List<EidolithStrataFixtureActivity.Observation>>? = null
            runOnMainSync {
                var opened = false // accessed only by the fixture worker
                fixture.begin({ index, step, surface ->
                    if (index == 1 && step == 0) {
                        val ready = EidolithStrataPresentation.openSession(surface, shader)
                        check(ready == "Vulkan session ready") { ready }
                        opened = true
                        check(EidolithStrataPresentation.sessionIdentity()?.matches(Regex("vkws1:[0-9a-f]{88}")) == true) {
                            "Persistent session lacked a valid numeric Vulkan identity"
                        }
                        check(EidolithStrataPresentation.openSession(surface, shader) ==
                            "Unavailable: session already open on worker")
                    }
                    render(index, step, surface, shader)
                }, { index ->
                    if (index == 1 && opened) {
                        EidolithStrataPresentation.closeSession()
                        EidolithStrataPresentation.closeSession() // must be idempotent
                        check(EidolithStrataPresentation.sessionIdentity() == null)
                        val untouched = ByteArray(4096) { 0x5a }
                        check(EidolithStrataPresentation.presentSession(
                            untouched, ByteBuffer.allocateDirect(16), -9, 101,
                        ) == "Unavailable: no session on worker")
                        check(untouched.all { it == 0x5a.toByte() })
                    }
                }) {
                    outcome = it
                    finished.countDown()
                }
            }
            check(finished.await(60, TimeUnit.SECONDS)) { "No matching textures consumed within 60 seconds" }
            val observed = checkNotNull(outcome).getOrThrow()
            check(observed.map { it.pane to it.step } == listOf(0 to 0) + (0..4).map { 1 to it })
            runOnMainSync { fixture.finish() }
            activity = null
            enterPhase("retirement")
            EidolithStrataRetirement.verify(this, shader) { index, step, surface ->
                render(index, step, surface, shader)
            }
            enterPhase("seeded")
            val seededReport = EidolithSeededStrataReplay.verify(this, shader)
            enterPhase("wide")
            val wideReport = EidolithWideViewportReplay.verify(this)
            enterPhase("captured-canvas-replay")
            val capturedCanvasReport = EidolithWideViewportReplay.verify(this, liveCapture = true)
            enterPhase("canvas")
            runOnMainSync { verifyCaveFossilCanvas(); verifySkylineRidgeCanvas() }
            val transactionNanos = observed.joinToString(",") { it.verificationTransactionNanos.toString() }
            reply.putString("stream", "\nEIDOLITH_ANDROID_RUST_STRATA_TEXTURE_PASS: " +
                "6 full RGBA8 digests; 17 RGB texture probes each; hidden=$hiddenDigest revealed=$revealedDigest\n" +
                "EIDOLITH_ANDROID_RUST_STRATA_TRAVERSE: " + camera.joinToString(",") { it.digest } +
                "\nEIDOLITH_ANDROID_RUST_STRATA_VERIFICATION_TRANSACTION_NS: $transactionNanos\n" +
                "EIDOLITH_ANDROID_PERSISTENT_SESSION_PASS: 1 open; 5 frames; duplicate open and post-close submit rejected\n" +
                "EIDOLITH_ANDROID_STRATA_RETIREMENT_PASS: detached held texture; retired once; reopened fresh texture\n" +
                "$seededReport\n$wideReport\n$capturedCanvasReport\nEIDOLITH_ANDROID_FOSSIL_CANVAS_PASS\nEIDOLITH_ANDROID_SKYLINE_CANVAS_PASS\n")
            Activity.RESULT_OK
        } catch (failure: Throwable) {
            reply.putString("stream", "\nEIDOLITH_ANDROID_RUST_STRATA_TEXTURE_FAIL: phase=$phase; ${failure.stackTraceToString()}\n")
            Activity.RESULT_CANCELED
        } finally {
            activity?.let { fixture -> runOnMainSync { fixture.finish() } }
        }
        finish(code, reply)
    }

    private fun loadShader(): ByteArray = targetContext.assets.open("eidolith_strata.spv").use { stream ->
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

    /** Offscreen qualification alone never supplies WSI evidence. */
    private fun requireAhbObservation(done:CountDownLatch,fixture:EidolithStrataFixtureActivity,
                                      stage:AtomicReference<String>) {
        if(done.await(25,TimeUnit.SECONDS)) return
        val sampled=CountDownLatch(1)
        val observation=AtomicReference("main snapshot unavailable")
        // Do not introduce an unbounded main-thread query after a timeout.
        fixture.runOnUiThread {
            try { observation.set(fixture.describeObservationProgress()) }
            catch(problem:RuntimeException) { observation.set(problem.javaClass.simpleName) }
            finally { sampled.countDown() }
        }
        sampled.await(750,TimeUnit.MILLISECONDS)
        error("Vulkan lab did not observe fallback buffer; phase=${stage.get()}; ${observation.get()}")
    }

    private fun verifyExportTerrain(): String {
        check(targetContext.packageName == "com.shamelessabyss.vesperwake.eidolithstratalab")
        val shader=loadShader()
        val fixture=startActivitySync(Intent(targetContext,EidolithStrataFixtureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as EidolithStrataFixtureActivity
        val done=CountDownLatch(1)
        var verdict:String?=null
        var finished:Result<List<EidolithStrataFixtureActivity.Observation>>?=null
        val stage=AtomicReference("before_surface_worker")
        try {
            runOnMainSync {
                fixture.beginObservationSeries(1,{ _,_,surface ->
                    stage.set("terrain_worker_started")
                    verdict=EidolithExportTerrainSmoke.verify(surface,targetContext.assets,stage::set)
                    stage.set("terrain_result_ready_fallback_enter")
                    render(0,0,surface,shader)
                    stage.set("fallback_returned_awaiting_texture")
                },{}) { result -> finished=result; done.countDown() }
            }
            requireAhbObservation(done,fixture,stage)
            check(checkNotNull(finished).getOrThrow().size==1)
            return "${checkNotNull(verdict)}; original WSI observed"
        } finally { runOnMainSync { fixture.finish() } }
    }

    private fun verifyAndroidBufferInterop(terrainCopy: Boolean = false, exportSmoke: Boolean = false): String {
        check(targetContext.packageName == "com.shamelessabyss.vesperwake.eidolithstratalab")
        val shader = loadShader()
        val fixture = startActivitySync(Intent(targetContext, EidolithStrataFixtureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as EidolithStrataFixtureActivity
        val finished = CountDownLatch(1)
        var verdict: EidolithInteropQualification.Verdict? = null
        var observation: Result<List<EidolithStrataFixtureActivity.Observation>>? = null
        val stage=AtomicReference("before_surface_worker")
        try {
            runOnMainSync {
                fixture.beginObservationSeries(1, { _, _, surface ->
                    val mode = if (exportSmoke) EidolithInteropQualification.Mode.EXPORT_SENTINEL
                        else if (terrainCopy) EidolithInteropQualification.Mode.TERRAIN_COPY
                        else EidolithInteropQualification.Mode.SENTINEL
                    stage.set("sentinel_worker_started")
                    val witness = EidolithInteropQualification.run(mode, targetContext.assets, surface) {
                        stage.set("witness_" + it)
                    }
                    check(witness.state == EidolithInteropQualification.State.PASS ||
                        witness.state == EidolithInteropQualification.State.UNSUPPORTED) {
                        witness.detail ?: "Hardware buffer qualification failed."
                    }
                    if (witness.state == EidolithInteropQualification.State.PASS) {
                        // Assert the route, not merely a generic success enum.
                        val expectedRoute = when {
                            exportSmoke -> "EIDOLITH_ANDROID_AHB_EXPORT_PASS: 63 exact Vulkan-exported pixels after producer retirement"
                            terrainCopy -> "EIDOLITH_ANDROID_TERRAIN_COPY_PASS: 147456 canonical premultiplied RGBA bytes after producer retirement"
                            else -> "EIDOLITH_ANDROID_AHB_PASS: 63 exact imported pixels after producer retirement"
                        }
                        check(witness.marker == expectedRoute) { "Wrong AHB evidence route" }
                    }
                    verdict = witness
                    // Instrumentation also observes an actual original WSI
                    // frame. The owner-launched app does not claim this suffix.
                    stage.set("sentinel_${witness.state.name}_fallback_enter")
                    render(0, 0, surface, shader)
                    stage.set("fallback_returned_awaiting_texture")
                }, {}) { result ->
                    observation = result
                    finished.countDown()
                }
            }
            requireAhbObservation(finished,fixture,stage)
            check(checkNotNull(observation).getOrThrow().size == 1)
            val witness = checkNotNull(verdict)
            return when (witness.state) {
                EidolithInteropQualification.State.PASS -> "${witness.marker}; original WSI observed"
                EidolithInteropQualification.State.UNSUPPORTED -> "${witness.marker}: original WSI observed"
                EidolithInteropQualification.State.FAIL,
                EidolithInteropQualification.State.CANCELLED -> error(witness.detail ?: "Hardware buffer qualification failed.")
            }
        } finally {
            runOnMainSync { fixture.finish() }
        }
    }

    private fun render(index: Int, step: Int, surface: Surface, shader: ByteArray): ByteArray {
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
        val crop = if (index == 0) Crop(-9, 101, hiddenDigest) else camera[step]
        val result = if (index == 0) {
            EidolithStrataPresentation.present(surface, shader, proof, view, crop.left, crop.top)
        } else {
            if (step == 1) {
                val truncated = view.duplicate().apply { limit(limit() - 1) }
                check(EidolithStrataPresentation.presentSession(proof, truncated, crop.left, crop.top) == rejected)
                check(proof.all { it == 0x5a.toByte() })
            }
            EidolithStrataPresentation.presentSession(proof, view, crop.left, crop.top)
        }
        check(result == "Vulkan atlas queued") { "Android Vulkan case $index/$step: $result" }
        val digest = MessageDigest.getInstance("SHA-256").digest(proof)
            .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        check(digest == crop.digest) {
            "GPU readback for case $index/$step differs from scalar reference: $digest"
        }
        return proof
    }

    private data class Crop(val left: Int, val top: Int, val digest: String)

    private companion object {
        const val rejected = "Unavailable: invalid EDF1 frame or crop"
        // Full 32x32 RGBA8, generated from eidolith_strata_reference.hpp using
        // the hidden and revealed material grids in tests/eidolith_frame_strata.cpp.
        const val hiddenDigest = "f12156c9804909ee26c6c715d87a9341010c3550636f614dd7660c4a7b2cc9f9"
        const val revealedDigest = "ab330f0df8b1aa01740e90a1289e54edb2ec49a2ab949572bbfe19929d0304dc"
        val camera = listOf(
            Crop(-9, 101, revealedDigest),
            Crop(-8, 101, "9e977b42b21a89762325b85658f8788b442b166b640beba283d3a7fde9df9783"),
            Crop(-8, 100, "6e8ac8d74fc79d643cabd345b9224774a19617b2260930b9b1ad6fb9508aa3f6"),
            Crop(-9, 100, "fa085bf79a5cc291067f9dc1994bc753b5f685c69bda610f7c1295700babeb51"),
            Crop(-9, 101, revealedDigest),
        )
    }
}
