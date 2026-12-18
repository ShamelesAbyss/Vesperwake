// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.shamelessabyss.vesperwake.BuildConfig
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank
import com.shamelessabyss.vesperwake.core.EidolithViewportWire
import com.shamelessabyss.vesperwake.core.OreVisibility
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.verifyCaveFossilCanvas
import com.shamelessabyss.vesperwake.verifySkylineRidgeCanvas
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Verify hidden/revealed Rust → Vulkan frames and walk a camera crop around a closed loop. */
class EidolithStrataFixtureSmoke : Instrumentation() {
    private var terrainCopyRequested = false
    private var ahbRequested = false
    private var pacingRequested = false
    private var noReadbackRequested = false
    private var fieldChunkBindingRequested = false
    private var fieldNativeTerrainRequested = false
    private var fieldFallbackRequested = false
    private var gameParityMode:String? = null
    private var coldPhase:String? = null
    private var coldSnapshot:String? = null
    private var physicalFieldRequested = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        terrainCopyRequested = arguments?.getString("eidolithTerrainCopy") == "true"
        ahbRequested = arguments?.getString("eidolithAhbWitness") == "true"
        pacingRequested = arguments?.getString("eidolithPacing") == "true"
        noReadbackRequested = arguments?.getString("eidolithNoReadback") == "true"
        fieldChunkBindingRequested = arguments?.getString("eidolithFieldChunkBinding") == "true"
        fieldNativeTerrainRequested = arguments?.getString("eidolithFieldNativeTerrain") == "true"
        fieldFallbackRequested = arguments?.getString("eidolithFieldFallback") == "true"
        physicalFieldRequested = arguments?.getString("eidolithFieldPhysical") == "true"
        gameParityMode = arguments?.getString("eidolithGameParity")
        coldPhase = arguments?.getString("eidolithGameColdPhase")
        coldSnapshot = arguments?.getString("eidolithGameColdSnapshot")
        start()
    }

    override fun onStart() {
        val reply = Bundle()
        if(coldPhase!=null || coldSnapshot!=null) {
            val result=runCatching {
                check(gameParityMode==null && !listOf(fieldNativeTerrainRequested,fieldFallbackRequested,
                    physicalFieldRequested,fieldChunkBindingRequested,terrainCopyRequested,ahbRequested,pacingRequested,
                    noReadbackRequested).any { it }) { "Run cold witness separately" }
                when(coldPhase) {
                    "prepare" -> { check(coldSnapshot==null); EidolithGameParitySmoke.verify(this,true,coldPrepare=true) }
                    "reopen" -> EidolithGameParitySmoke.verifyColdOpen(this,checkNotNull(coldSnapshot))
                    else -> error("Invalid isolated cold phase")
                }
            }
            reply.putString("stream",result.getOrNull()?.let { "\n$it\n" } ?:
                "\nEIDOLITH_COLD_REOPEN_NONPASS\n")
            finish(if(result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,reply)
            return
        }
        gameParityMode?.let { mode ->
            val result=runCatching {
                check(mode=="canvas" || mode=="export") { "Explicit canvas/export mode required" }
                check(!listOf(fieldNativeTerrainRequested, fieldFallbackRequested, physicalFieldRequested,
                    fieldChunkBindingRequested, terrainCopyRequested,
                    ahbRequested, pacingRequested, noReadbackRequested).any { it }) { "Run parity in its own isolated fixture" }
                EidolithGameParitySmoke.verify(this,export=mode=="export")
            }
            reply.putString("stream",result.fold(
                onSuccess={ "\n$it\n" },
                onFailure={ "\nEIDOLITH_GAME_PARITY_FAIL: ${it.stackTraceToString()}\n" },
            ))
            finish(if(result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,reply)
            return
        }
        if((BuildConfig.EIDOLITH_FIELD_TERRAIN || physicalFieldRequested || fieldFallbackRequested) &&
            !fieldNativeTerrainRequested && !fieldFallbackRequested) {
            reply.putString("stream", "\nEIDOLITH_ISOLATED_FIELD_TERRAIN_FAIL: only the Field terrain scenario is enabled for this APK\n")
            finish(Activity.RESULT_CANCELED,reply)
            return
        }
        if(fieldChunkBindingRequested || fieldNativeTerrainRequested || fieldFallbackRequested) {
            val result=runCatching {
                check(listOf(fieldChunkBindingRequested,fieldNativeTerrainRequested,fieldFallbackRequested,pacingRequested,
                    noReadbackRequested,ahbRequested,terrainCopyRequested).count { it }==1)
                check(!physicalFieldRequested || fieldNativeTerrainRequested)
                when {
                    fieldFallbackRequested -> EidolithFieldFallbackSmoke.verify(this)
                    fieldNativeTerrainRequested -> EidolithFieldNativeTerrainSmoke.verify(this,physicalFieldRequested)
                    else -> EidolithFieldChunkBindingSmoke.verify(this)
                }
            }
            reply.putString("stream",result.fold(
                onSuccess={ "\n$it\n" },
                onFailure={ "\nEIDOLITH_ISOLATED_FIELD_TERRAIN_FAIL: ${it.stackTraceToString()}\n" },
            ))
            finish(if(result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,reply)
            return
        }
        if (pacingRequested || noReadbackRequested || ahbRequested || terrainCopyRequested) {
            val marker = when {
                terrainCopyRequested -> "EIDOLITH_ANDROID_TERRAIN_COPY_FAIL"
                ahbRequested -> "EIDOLITH_ANDROID_AHB_FAIL"
                pacingRequested -> "EIDOLITH_PACING_CAPTURE_FAIL"
                else -> "EIDOLITH_NO_READBACK_FAIL"
            }
            val result = runCatching {
                check(listOf(pacingRequested, noReadbackRequested, ahbRequested, terrainCopyRequested).count { it } == 1) {
                    "Run one evidence mode per instrumentation"
                }
                when {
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
            finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, reply)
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

    private fun verifyAndroidBufferInterop(terrainCopy: Boolean = false): String {
        check(targetContext.packageName == "com.shamelessabyss.vesperwake.eidolithstratalab")
        val shader = loadShader()
        val fixture = startActivitySync(Intent(targetContext, EidolithStrataFixtureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as EidolithStrataFixtureActivity
        val finished = CountDownLatch(1)
        var pixels = 0
        var observation: Result<List<EidolithStrataFixtureActivity.Observation>>? = null
        try {
            runOnMainSync {
                fixture.beginObservationSeries(1, { _, _, surface ->
                    check(Looper.myLooper() !== Looper.getMainLooper())
                    if (Build.VERSION.SDK_INT >= 29) {
                        val tiles = if (terrainCopy) terrainCopyWitnessDescriptors() else null
                        val bank = if (terrainCopy) EidolithTerrainTileBank.prepare(targetContext.assets).pixels() else null
                        val started = if (bank != null && tiles != null) {
                            check(bank.isReadOnly && bank.isDirect && bank.position() == 0 &&
                                bank.remaining() == EidolithTerrainTileBank.BYTE_COUNT)
                            // Even a bad final descriptor must fail before any GPU
                            // admission or commands, leaving the valid request free to start.
                            val invalid = tiles.copyOf().apply { this[lastIndex] = 240 }
                            check(EidolithAhbBridge.nativeBeginTerrain(surface, bank, invalid) == -3)
                            check(EidolithAhbBridge.nativeEnd()) { "Bad descriptors acquired a native ticket" }
                            EidolithAhbBridge.nativeBeginTerrain(surface, bank, tiles)
                        } else EidolithAhbBridge.nativeBegin(surface)
                        when (started) {
                            0 -> Unit // no matching Vulkan/Android buffer capability
                            1 -> {
                                var ownerOpen = true
                                var primary: Throwable? = null
                                fun endOwner() {
                                    val retired = EidolithAhbBridge.nativeEnd()
                                    ownerOpen = false
                                    check(retired) { "Timed-out Vulkan work quarantined until lab process exit" }
                                }
                                try {
                                    val foreignEnd = FutureTask<Boolean> { EidolithAhbBridge.nativeEnd() }
                                    Thread(foreignEnd, "eidolith-witness-foreign-close").apply {
                                        isDaemon = true
                                        start()
                                    }
                                    check(!foreignEnd.get(1, TimeUnit.SECONDS)) { "Foreign thread ended the active owner" }
                                    val deadline = SystemClock.uptimeMillis() + 1_200
                                    while (true) {
                                        when (EidolithAhbBridge.nativePoll()) {
                                            0 -> check(SystemClock.uptimeMillis() < deadline) { "Buffer fence timed out" }
                                            1 -> break
                                            else -> error("Buffer fence failed")
                                        }
                                        SystemClock.sleep(3)
                                    }
                                    checkNotNull(EidolithAhbBridge.nativeTake()).use { javaLease ->
                                        val duplicate = EidolithAhbBridge.nativeTake()
                                        if (duplicate != null) {
                                            if (duplicate !== javaLease) duplicate.close()
                                            error("Published a second Java lease")
                                        }
                                        endOwner()
                                        // Native VkDevice, image, owner and native AHB refs are now
                                        // retired. The only surviving producer handle is Java's lease.
                                        pixels = if (bank != null && tiles != null)
                                            qualifyTerrainCopyWitness(javaLease, bank, tiles)
                                        else qualifyAhbPixelWitness(javaLease)
                                    }
                                } catch (cause: Throwable) {
                                    primary = cause
                                    throw cause
                                } finally {
                                    if (ownerOpen) {
                                        try { endOwner() } catch (closeFailure: Throwable) {
                                            val cause = primary
                                            if (cause == null) throw closeFailure
                                            if (cause !== closeFailure) cause.addSuppressed(closeFailure)
                                        }
                                    }
                                }
                            }
                            -2 -> error("Android buffer witness could not initialize its independent WSI prerequisite")
                            -3 -> error("Validated terrain descriptor rejected by native producer")
                            else -> error("Android buffer producer failed after capability selection")
                        }
                    }
                    // Always verify the original Vulkan 1.0 path still submits a
                    // known image and the TextureView actually sees the buffer.
                    render(0, 0, surface, shader)
                }, {}) { result ->
                    observation = result
                    finished.countDown()
                }
            }
            check(finished.await(25, TimeUnit.SECONDS)) { "Vulkan lab did not observe fallback buffer" }
            check(checkNotNull(observation).getOrThrow().size == 1)
            if (terrainCopy) return when (pixels) {
                0 -> "EIDOLITH_ANDROID_TERRAIN_COPY_UNSUPPORTED: original WSI observed"
                192 * 192 * 4 -> "EIDOLITH_ANDROID_TERRAIN_COPY_PASS: 147456 canonical premultiplied RGBA bytes after producer retirement; original WSI observed"
                else -> error("Incomplete terrain-copy comparison: $pixels bytes")
            }
            return when (pixels) {
                0 -> "EIDOLITH_ANDROID_AHB_UNSUPPORTED: original WSI observed"
                63 -> "EIDOLITH_ANDROID_AHB_PASS: 63 exact imported pixels after producer retirement; original WSI observed"
                else -> error("Incomplete sentinel comparison: $pixels pixels")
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
