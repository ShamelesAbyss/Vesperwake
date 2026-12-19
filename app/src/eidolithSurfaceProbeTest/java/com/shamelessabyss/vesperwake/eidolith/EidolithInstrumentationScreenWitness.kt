// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.UiAutomation
import android.graphics.Rect
import java.util.concurrent.Executor

/** Instrumentation source only. Never add to the owner-facing standalone diagnostic. */
internal class EidolithInstrumentationScreenWitness(
    private val automation: UiAutomation,
    private val captureExecutor: Executor,
) : EidolithExternalScreenWitness {
    override fun capture(rect: Rect, reply: (IntArray?) -> Unit) {
        captureExecutor.execute {
            val capture = try { automation.takeScreenshot() } catch (_: RuntimeException) { null }
            if (capture == null) { reply(null); return@execute }
            try {
                val contained = Rect(0,0,capture.width,capture.height).contains(rect)
                if (!contained || rect.width() != EidolithSurfaceFixture.WIDTH ||
                    rect.height() != EidolithSurfaceFixture.HEIGHT) { reply(null); return@execute }
                val pixels = IntArray(rect.width()*rect.height())
                capture.getPixels(pixels,0,rect.width(),rect.left,rect.top,rect.width(),rect.height())
                reply(pixels)
            } catch (_: RuntimeException) { reply(null) }
            finally { capture.recycle() }
        }
    }
}
