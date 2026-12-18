// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.content.Intent
import android.content.res.AssetManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Connect the host compositor's exact fixture to actual Android Vulkan and TextureView. */
internal object EidolithWideViewportReplay {
    fun verify(instrument: Instrumentation, liveCapture: Boolean = false): String {
        val fixtureName = if (liveCapture) "live" else "case"
        val marker = if (liveCapture) "EIDOLITH_ANDROID_CANVAS_CAPTURE_REPLAY_PASS"
            else "EIDOLITH_ANDROID_WIDE_VIEWPORT_PASS"
        val assets = instrument.targetContext.assets
        val shader = assets.bounded("eidolith-wide/viewport.spv", 65536)
        val fixtures = (0..1).map { index ->
            EidolithWideViewportActivity.Fixture(
                assets.bounded("eidolith-wide/$fixtureName-$index.words", 68 * 1024),
                assets.bounded("eidolith-wide/$fixtureName-$index.rgba", 192 * 128 * 4),
            )
        }
        check(!fixtures[0].expected.contentEquals(fixtures[1].expected))
        val activity = instrument.startActivitySync(
            Intent(instrument.targetContext, EidolithWideViewportActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as EidolithWideViewportActivity
        val done = CountDownLatch(1)
        var outcome: Result<List<String>>? = null
        try {
            instrument.runOnMainSync {
                activity.begin(shader, fixtures) { result ->
                    outcome = result
                    done.countDown()
                }
            }
            check(done.await(60, TimeUnit.SECONDS)) { "Wide Android viewport was not consumed and matched" }
            val hashes = checkNotNull(outcome).getOrThrow()
            check(hashes.size == 2 && hashes[0] != hashes[1])
            return "$marker: 2 draws; 137x73; all RGB pixels; ${hashes.joinToString(",")}"
        } finally {
            instrument.runOnMainSync { activity.finish() }
        }
    }

    private fun AssetManager.bounded(name: String, maximum: Int): ByteArray = open(name).use { stream ->
        val bytes = ByteArray(maximum + 1)
        var count = 0
        while (count < bytes.size) {
            val read = stream.read(bytes, count, bytes.size - count)
            if (read < 0) break
            check(read != 0)
            count += read
        }
        check(count in 1..maximum) { "Wide asset out of bounds: $name ($count)" }
        bytes.copyOf(count)
    }
}
