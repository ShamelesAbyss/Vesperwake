package com.shamelessabyss.vesperwake

import android.app.Activity
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

/** Opt-in, low-frequency QA capture. UI thread only; no input injection or save access. */
internal class OverdriveDiagnostics(
    private val activity: Activity,
    private val observationPhase: () -> String?,
    private val viewportPlayable: () -> Boolean,
    private val readLumen: () -> String,
    private val readSentinel: () -> String,
    private val postureLabel: () -> String,
    private val foldCount: () -> Long,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val rows = ArrayList<JSONObject>()
    private var startedMs: Long? = null
    private var stoppedMs: Long? = null
    private var stopReason: String? = null
    private var lastMemorySampleMs: Long? = null
    private val power = activity.getSystemService(PowerManager::class.java)

    val running: Boolean get() = startedMs != null && stoppedMs == null

    private val sampler = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtime()
            val start = startedMs ?: return
            if (now - start >= MAX_TIME_MS || rows.size >= MAX_ROWS) {
                stop("capture_limit")
                return
            }
            observationPhase()?.let { rows.add(readSample(now, start, it)) }
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    fun start() {
        handler.removeCallbacks(sampler)
        rows.clear()
        startedMs = SystemClock.elapsedRealtime()
        stoppedMs = null
        stopReason = null
        lastMemorySampleMs = null
        handler.postDelayed(sampler, INTERVAL_MS)
    }

    fun stop(reason: String = "tester_stopped") {
        if (!running) return
        stoppedMs = SystemClock.elapsedRealtime()
        stopReason = reason
        handler.removeCallbacks(sampler)
    }

    private fun readSample(now: Long, start: Long, phase: String): JSONObject {
        val root = runCatching { JSONObject(readLumen()) }.getOrNull()
        val lumen = root?.optJSONObject("lumen") ?: root
        val sentinel = runCatching { JSONObject(readSentinel()) }.getOrNull()
        val proven = lumen?.opt("proven_direct_vulkan") == true &&
            lumen?.opt("active_backend") == "DIRECT_VULKAN"
        val refresh = if (Build.VERSION.SDK_INT >= 30) {
            activity.display?.refreshRate?.takeIf { it.isFinite() && it > 0f }
        } else {
            null
        }
        val thermal = if (Build.VERSION.SDK_INT >= 29) {
            runCatching { power?.currentThermalStatus }.getOrNull()
        } else {
            null
        }
        val elapsedSinceMemory = lastMemorySampleMs?.let { now - it }
        val memoryDue = elapsedSinceMemory == null || elapsedSinceMemory >= MEMORY_INTERVAL_MS
        val pss = if (memoryDue) {
            lastMemorySampleMs = now
            runCatching { Debug.getPss().takeIf { it > 0L } }.getOrNull()
        } else {
            null
        }
        return JSONObject().apply {
            put("since_start_ms", now - start)
            put("phase", phase)
            put("posture", postureLabel())
            put("viewport_playable", viewportPlayable())
            put("physical_fold_transitions_total", foldCount())
            put("reported_display_mode_hz", refresh ?: JSONObject.NULL)
            put("thermal_status", thermal ?: JSONObject.NULL)
            put("process_pss_kib", pss ?: JSONObject.NULL)
            put("process_pss_state", if (!memoryDue) "not_due" else if (pss == null) "unavailable" else "sampled")
            val render = JSONObject().apply {
                put("backend", lumen?.optString("active_backend")?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                put("direct_vulkan_proven", lumen?.opt("proven_direct_vulkan") as? Boolean ?: JSONObject.NULL)
                put("request_epoch", number(lumen, "request_epoch"))
                put("surface_generation", number(lumen, "surface_generation"))
                put("swapchain_width", number(lumen, "swapchain_width"))
                put("swapchain_height", number(lumen, "swapchain_height"))
                put("accepted_vulkan_presents_total", number(lumen, "actual_presents_accepted"))
                put("fallback_reason", lumen?.optString("fallback_reason")?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                put("last_vulkan_pass_us",
                    if (proven && lumen?.opt("gpu_timestamps_supported") == true) number(lumen, "gpu_pass_us")
                    else JSONObject.NULL)
            }
            put("render", render)
            put("sentinel", JSONObject().apply {
                put("interval_sample_count", number(sentinel, "interval_sample_count"))
                put("callback_interval_us_p50", number(sentinel, "frame_interval_p50_us"))
                put("callback_interval_us_p95", number(sentinel, "frame_interval_p95_us"))
                put("callback_interval_us_p99", number(sentinel, "frame_interval_p99_us"))
                put("callback_interval_fps_estimate", number(sentinel, "callback_interval_fps"))
                put("active_play_freezes_total", number(sentinel, "active_play_freezes"))
            })
        }
    }

    /** Caller exports this through the existing local Android document picker. */
    fun snapshot(): JSONObject? {
        val start = startedMs ?: return null
        return JSONObject().apply {
            put("schema", "vesperwake.overdrive-stress.v1")
            put("running", running)
            put("elapsed_ms", (stoppedMs ?: SystemClock.elapsedRealtime()) - start)
            put("stop_reason", stopReason ?: JSONObject.NULL)
            put("sampling_period_ms", INTERVAL_MS)
            put("row_count", rows.size)
            put("panel_fps", JSONObject.NULL)
            put("measurement_scope", "Sparse focused-gameplay and surface-recovery observations. Compare timing only within active_play rows. SENTINEL fields are rolling callback summaries, not presented-frame intervals. Vulkan accepted presents do not establish panel FPS. GPU is the latest reported pass, not end-to-end GPU load. PSS is app-process proportional memory, not GPU memory. Null means unavailable or not sampled.")
            put("rows", JSONArray(rows))
        }
    }

    private fun number(obj: JSONObject?, key: String): Any =
        (obj?.opt(key) as? Number)?.takeIf { it.toDouble().isFinite() && it.toDouble() >= 0.0 } ?: JSONObject.NULL

    companion object {
        private const val INTERVAL_MS = 2_000L
        private const val MEMORY_INTERVAL_MS = 15_000L
        private const val MAX_TIME_MS = 12 * 60 * 1000L
        private const val MAX_ROWS = 360
    }
}
