// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.LinearLayout
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A separate, serial no-readback experiment; not the pixel correctness fixture. */
internal object EidolithPacingTraceSmoke {
    private const val FRAME_SIDE = 128
    private const val WARMUP = 8
    private const val SAMPLES = 24
    private const val PERIOD_NS = 16_666_667L
    private const val REFERENCE = "prepare-every-frame"
    private const val CANDIDATE = "reuse-immutable-frame"
    private const val TRACE_NAME = "eidolith-matched-pacing.json"

    /**
     * Call on the Instrumentation thread from an explicit runner argument.
     * Returns only when output has been written; even partial traces keep lost
     * slots, but a truncated run fails the experiment's qualification message.
     */
    fun capture(runner: Instrumentation): String {
        check(Build.VERSION.SDK_INT >= 30) { "Pacing fixture needs Android 11 or newer" }
        val target = runner.targetContext
        val traceFile = File(target.filesDir, TRACE_NAME)
        if (traceFile.exists()) check(traceFile.delete()) { "Cannot retire previous pacing trace" }
        val app = target.applicationInfo
        check(app.splitSourceDirs.isNullOrEmpty()) { "This fixture requires one exact installed APK" }
        val installedApk = File(app.sourceDir)
        check(installedApk.isFile && installedApk.length() in 1..268_435_456)
        val buildHash = installedApk.inputStream().use { input ->
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                md.update(buffer, 0, read)
            }
            md.digest().hex()
        }
        val route = EidolithSeededCameraRoute.referenceLoop()
        val shader = target.assets.open("eidolith_strata.spv").use { input ->
            val bytes = ByteArray(65_537)
            var used = 0
            while (used < bytes.size) {
                val read = input.read(bytes, used, bytes.size - used)
                if (read < 0) break
                check(read > 0)
                used += read
            }
            check(used in 20..65_536 && used % 4 == 0)
            bytes.copyOf(used)
        }
        val offsets = LongArray(WARMUP + SAMPLES) { it * PERIOD_NS }
        val routeBytes = ByteBuffer.allocate(8 * route.size + 8 * offsets.size).order(ByteOrder.LITTLE_ENDIAN)
        for (index in 0 until route.size) {
            routeBytes.putInt(route[index].origin.left).putInt(route[index].origin.top)
        }
        offsets.forEach { routeBytes.putLong(it) }
        val material = route.newRustInput()
        val materialHash = MessageDigest.getInstance("SHA-256").apply { update(material.duplicate()) }.digest().hex()
        val power = checkNotNull(target.getSystemService(PowerManager::class.java))
        val thermal = power.currentThermalStatus
        check(thermal < PowerManager.THERMAL_STATUS_SEVERE) { "Thermal state too high for timing capture" }
        var measuredRefresh = 0
        val activity = runner.startActivitySync(
            Intent(target, EidolithStrataFixtureActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as EidolithStrataFixtureActivity
        try {
            runner.runOnMainSync {
                measuredRefresh = ((activity.display?.refreshRate ?: 0f) * 1000).toInt()
            }
            var capture: EidolithPacingCapture? = null
            var selectedIdentity: String? = null
            val routeHash = MessageDigest.getInstance("SHA-256").digest(routeBytes.array()).hex()
            val incomplete = mutableListOf<String>()
            listOf(REFERENCE, CANDIDATE, CANDIDATE, REFERENCE).forEachIndexed { index, variant ->
                check(power.currentThermalStatus == thermal) { "Thermal status changed before run $index" }
                val output = ByteBuffer.allocateDirect(EidolithJniLab.MAX_OUTPUT_BYTES)
                val firstSize = EidolithJniLab.prepare(material.duplicate(), output)
                check(firstSize > 0)
                val exactFrame = output.asReadOnlyBuffer().apply { limit(firstSize) }
                val texture = PaceTexture(runner, activity)
                try {
                    val window = texture.acquire()
                    val status = EidolithStrataPresentation.openSession(window, shader)
                    check(status == "Vulkan session ready") { status }
                    texture.ownsSession = true
                    val identity = checkNotNull(EidolithStrataPresentation.sessionIdentity()) {
                        "The live Vulkan session did not supply its configuration"
                    }
                    check(Regex("vkws1:[0-9a-f]{88}").matches(identity))
                    check(identity.substring(78,86).toInt(16) == FRAME_SIDE &&
                        identity.substring(86,94).toInt(16) == FRAME_SIDE) {
                        "Live swapchain dimensions disagree with the pacing viewport"
                    }
                    val experiment = capture ?: EidolithPacingCapture(
                        REFERENCE, CANDIDATE,
                        EidolithPacingCapture.Context(
                            buildHash, routeHash, materialHash,
                            label("${Build.MODEL} API ${Build.VERSION.SDK_INT}"),
                            identity, "serial TextureView",
                            "android-thermal-$thermal", FRAME_SIDE, FRAME_SIDE, measuredRefresh,
                        ),
                        WARMUP, SAMPLES, PERIOD_NS, offsets,
                    ).also { selectedIdentity = identity; capture = it }
                    check(identity == selectedIdentity) { "Selected Vulkan configuration changed during comparison" }
                    val run = experiment.openRun(variant, now() + 30_000_000L, steadyState = true, readback = false)
                    val nativeTimes = LongArray(4)
                    for (slot in offsets.indices) {
                        waitUntil(run.scheduledAt(slot))
                        run.record(slot, EidolithPacingCapture.Stage.START, now())
                        if (variant == REFERENCE) {
                            check(EidolithJniLab.prepare(material.duplicate(), output) == firstSize) {
                                "Repeated preparation changed the immutable frame length"
                            }
                        }
                        run.record(slot, EidolithPacingCapture.Stage.PREPARED, now())
                        // JNI handoff is the common BOOTTIME boundary; do not
                        // translate absolute C++ steady_clock readings.
                        val dispatch = now()
                        val pending = texture.arm(dispatch)
                        run.record(slot, EidolithPacingCapture.Stage.SUBMITTED, dispatch)
                        val point = route[slot % route.size].origin
                        val outcome = EidolithStrataPresentation.presentTiming(nativeTimes, exactFrame, point.left, point.top)
                        val returned = now()
                        if (outcome != "Vulkan timing queued") {
                            incomplete += "run $index slot $slot: $outcome"
                            break
                        }
                        check(nativeTimes[0] > 0 && nativeTimes.asList().zipWithNext().all { it.first <= it.second }) {
                            "Native timing evidence absent or inverted"
                        }
                        // A successful call observed the fence inside JNI;
                        // this upper observation includes JNI return overhead.
                        run.record(slot, EidolithPacingCapture.Stage.GPU_FENCE_OBSERVED, returned)
                        val consumed = texture.awaitFrame(pending, firstBuffer = slot == 0)
                        if (consumed == null) {
                            incomplete += "run $index slot $slot: no identifiable new texture buffer; " +
                                texture.describe(pending)
                            break
                        }
                        run.record(slot, EidolithPacingCapture.Stage.TEXTURE_CONSUMED, consumed)
                    }
                    // Preserve all missing scheduled slots without inventing
                    // elapsed observation points if the serial path stopped early.
                    waitUntil(run.scheduledAt(offsets.lastIndex))
                    run.finish(now())
                } finally {
                    texture.close()
                }
                runner.runOnMainSync {
                    check(((activity.display?.refreshRate ?: 0f) * 1000).toInt() == measuredRefresh) {
                        "Display refresh changed across runs"
                    }
                }
                check(power.currentThermalStatus == thermal) { "Thermal status changed during run $index" }
            }
            traceFile.writeText(checkNotNull(capture).toJson())
            check(incomplete.isEmpty()) { "Partial pacing trace saved: ${incomplete.joinToString()}" }
            return "EIDOLITH_MATCHED_NO_READBACK_TRACE: $TRACE_NAME; build-sha256=$buildHash; 4 runs; 24 measured slots; no FrameTimeline"
        } finally {
            runner.runOnMainSync { activity.finish() }
        }
    }

    /** One fresh surface per run and at most one submitted-but-unobserved frame. */
    private class PaceTexture(private val runner: Instrumentation, activity: Activity) :
        TextureView.SurfaceTextureListener {
        private val ready = CountDownLatch(1)
        private var texture: SurfaceTexture? = null
        private var surface: Surface? = null
        private var callbackGeneration = 0L
        private var latestRawTimestamp = 0L
        private var lastNonzeroTimestamp = 0L
        private var pending: Observation? = null
        private var deferred: SurfaceTexture? = null
        private var retired = false
        private var released = false
        var ownsSession = false // instrumentation thread only.

        class Observation(val dispatch: Long, val generation: Long, val baselineTimestamp: Long) {
            val received = CountDownLatch(1)
            var observedNs: Long? = null
        }

        init {
            runner.runOnMainSync {
                val view = TextureView(activity)
                view.surfaceTextureListener = this
                // Match the already proven observer's visible lower 128px
                // pane, but own a new SurfaceTexture for each measured run.
                val frame = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(Color.BLACK)
                    addView(View(activity), LinearLayout.LayoutParams(FRAME_SIDE, FRAME_SIDE))
                    addView(view, LinearLayout.LayoutParams(FRAME_SIDE, FRAME_SIDE))
                }
                activity.setContentView(frame)
            }
        }

        fun acquire(): Surface {
            check(ready.await(10, TimeUnit.SECONDS)) { "Pacing texture unavailable" }
            return synchronized(this) {
                check(!retired)
                Surface(checkNotNull(texture)).also { surface = it }
            }
        }

        @Synchronized
        fun arm(timestamp: Long): Observation {
            check(!retired && pending == null)
            return Observation(timestamp, callbackGeneration, lastNonzeroTimestamp).also { pending = it }
        }

        fun awaitFrame(frame: Observation, firstBuffer: Boolean): Long? {
            // Initial swapchain/window activation can be slower than later
            // slots. This changes only failure detection, not recorded clocks
            // or the fixed schedule/deadline used by the comparator.
            frame.received.await(if (firstBuffer) 2_500 else 750, TimeUnit.MILLISECONDS)
            return synchronized(this) {
                check(pending === frame)
                pending = null
                frame.observedNs
            }
        }

        @Synchronized
        fun describe(frame: Observation): String =
            "callbacks-after-arm=${callbackGeneration - frame.generation}, " +
                "arm-texture-ts=${frame.baselineTimestamp}, last-raw-texture-ts=$latestRawTimestamp, " +
                "last-nonzero-texture-ts=$lastNonzeroTimestamp, retired=$retired"

        fun close() {
            try {
                if (ownsSession) EidolithStrataPresentation.closeSession()
            } finally {
                surface?.release()
                runner.runOnMainSync {
                    synchronized(this) {
                        released = true
                        pending = null
                        deferred?.release()
                        deferred = null
                    }
                }
            }
        }

        @Synchronized
        override fun onSurfaceTextureAvailable(value: SurfaceTexture, width: Int, height: Int) {
            if (width == FRAME_SIDE && height == FRAME_SIDE) {
                texture = value
                latestRawTimestamp = value.timestamp
                lastNonzeroTimestamp = latestRawTimestamp
                ready.countDown()
            }
        }

        @Synchronized
        override fun onSurfaceTextureSizeChanged(value: SurfaceTexture, width: Int, height: Int) {
            if (width != FRAME_SIDE || height != FRAME_SIDE) {
                retired = true
                pending?.received?.countDown()
            }
        }

        @Synchronized
        override fun onSurfaceTextureUpdated(value: SurfaceTexture) {
            if (retired || released || texture !== value) return
            ++callbackGeneration
            val observed = now()
            val timestamp = value.timestamp
            latestRawTimestamp = timestamp
            // Producer timestamps are opaque buffer tokens here, not part of
            // the BOOTTIME trace. They are not required to be positive or to
            // increase; zero and duplicates are never arrival evidence.
            if (timestamp == 0L || timestamp == lastNonzeroTimestamp) return
            lastNonzeroTimestamp = timestamp
            val frame = pending ?: return
            if (callbackGeneration > frame.generation && timestamp != frame.baselineTimestamp &&
                observed >= frame.dispatch && frame.observedNs == null) {
                frame.observedNs = observed
                frame.received.countDown()
            }
        }

        @Synchronized
        override fun onSurfaceTextureDestroyed(value: SurfaceTexture): Boolean {
            retired = true
            pending?.received?.countDown()
            if (released) return true
            deferred = value
            return false
        }
    }

    private fun waitUntil(deadline: Long) {
        while (true) {
            val remaining = deadline - now()
            if (remaining <= 0) return
            Thread.sleep(remaining / 1_000_000L, (remaining % 1_000_000L).toInt())
        }
    }

    private fun now(): Long = SystemClock.elapsedRealtimeNanos()

    private fun label(value: String): String =
        value.replace(Regex("[^A-Za-z0-9_ +.:@/()-]"), "_").take(96)

    private fun ByteArray.hex(): String =
        joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}
