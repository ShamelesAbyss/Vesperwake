// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.content.Intent
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Exercise the native no-readback path, not a matched pacing measurement. */
internal object EidolithStrataNoReadback {
    fun verify(instrumentation: Instrumentation, shader: ByteArray): String {
        val route = EidolithSeededCameraRoute.referenceLoop()
        val fixture = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, EidolithStrataFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as EidolithStrataFixtureActivity
        val done = CountDownLatch(1)
        val samples = mutableListOf<LongArray>()
        var result: Result<List<EidolithStrataFixtureActivity.Observation>>? = null
        var frame: ByteBuffer? = null // Only the fixture worker uses native state.
        var open = false
        try {
            instrumentation.runOnMainSync {
                fixture.beginObservationOnly({ pane, step, surface ->
                    check(pane == 1)
                    if (step == 0) {
                        val status = EidolithStrataPresentation.openSession(surface, shader)
                        check(status == "Vulkan session ready") { status }
                        open = true
                        val output = ByteBuffer.allocateDirect(EidolithJniLab.MAX_OUTPUT_BYTES)
                        val written = EidolithJniLab.prepare(route.newRustInput(), output)
                        check(written in 34..EidolithJniLab.MAX_OUTPUT_BYTES)
                        frame = output.asReadOnlyBuffer().apply { limit(written) }
                    }
                    val packet = checkNotNull(frame)
                    val crop = route[step].origin
                    val times = LongArray(4) { -1L }
                    if (step == 1) {
                        val truncated = packet.duplicate().apply { limit(limit() - 1) }
                        check(EidolithStrataPresentation.presentTiming(times, truncated, crop.left, crop.top) ==
                            "Unavailable: invalid EDF1 frame or crop")
                        check(times.all { it == -1L })
                    }
                    val status = EidolithStrataPresentation.presentTiming(times, packet, crop.left, crop.top)
                    check(status == "Vulkan timing queued") { "No-readback step $step: $status" }
                    check(times[0] > 0 && times[0] <= times[1] && times[1] <= times[2] && times[2] <= times[3])
                    check(samples.lastOrNull()?.let { it[3] <= times[0] } != false)
                    samples += times
                }, { pane ->
                    if (pane == 1 && open) {
                        EidolithStrataPresentation.closeSession()
                        val oldTimes = LongArray(4) { -1L }
                        check(EidolithStrataPresentation.presentTiming(oldTimes, checkNotNull(frame), -16, 7) ==
                            "Unavailable: no session on worker")
                        check(oldTimes.all { it == -1L })
                    }
                }) { outcome -> result = outcome; done.countDown() }
            }
            check(done.await(45, TimeUnit.SECONDS)) { "No-readback texture observations did not complete" }
            val observed = checkNotNull(result).getOrThrow()
            check(observed.map { it.pane to it.step } == (0..4).map { 1 to it })
            check(samples.size == route.size)
            return "EIDOLITH_ANDROID_NO_READBACK_PASS: 5 requested buffers; 5 consumer observations; no FrameTimeline"
        } finally {
            instrumentation.runOnMainSync { fixture.finish() }
        }
    }
}
