// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.os.Build
import android.os.Handler
import android.view.FrameMetrics
import android.view.Window

/** Bind only after explicit opt-in on the isolated Field. Caller owns Window lifecycle and Handler. */
internal class EidolithOwnerFieldWindowMetrics(
    private val window: Window,
    handler: Handler,
    report: EidolithOwnerFieldReport
) : AutoCloseable {
    private var installed = false
    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
        val deadline = if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE) else -1L
        // Reuse framework callback only synchronously: no allocations or per-frame logs.
        report.windowFrame(metrics.getMetric(FrameMetrics.TOTAL_DURATION), deadline, dropped)
    }
    init {
        try { window.addOnFrameMetricsAvailableListener(listener, handler); installed = true }
        catch (_: IllegalStateException) { /* unsupported reports cannot qualify */ }
        catch (_: IllegalArgumentException) { /* unsupported reports cannot qualify */ }
    }
    val available: Boolean get() = installed
    override fun close() {
        if (!installed) return
        installed = false
        try { window.removeOnFrameMetricsAvailableListener(listener) }
        catch (_: IllegalArgumentException) { /* Window already disposed */ }
        catch (_: IllegalStateException) { /* Window already disposed */ }
    }
}
