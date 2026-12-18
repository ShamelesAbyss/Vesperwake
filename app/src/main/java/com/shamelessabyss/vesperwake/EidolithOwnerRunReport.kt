// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import org.json.JSONObject

/** All data is allowlisted. No world bytes, coordinates, user data or paths are serialized. */
internal object EidolithOwnerRunReport {
    enum class State(val label:String) {
        NOT_OBSERVED("Renderer not observed"),
        PAUSED("Renderer paused"),
        WORLD_UNAVAILABLE("Test world unavailable · export report"),
        NO_ENDPOINT("Canvas recovery: native endpoint unavailable"),
        NO_NATIVE_DRAW("Canvas recovery: no visible native terrain"),
        UNKNOWN("Renderer unverified: current draw could not be attributed"),
        NATIVE_TERRAIN("EIDOLITH Vulkan terrain · Canvas composition")
    }
    enum class Event { PAUSE, RESUME, VIEWPORT, MINE, SAVE_VERIFIED, SAVE_FAILED, OPEN_EXACT, OPEN_COMMITTED, OPEN_NEW, OPEN_FAILED }
    private val events = LongArray(Event.entries.size)
    val pacing by lazy(LazyThreadSafetyMode.NONE) { EidolithPlayablePacing() } // UI-only, keeps evidence on Activity reopen.
    private var verifiedWriteOrdinal:Long? = null
    private var restoredWriteOrdinal:Long? = null

    @Synchronized fun write(receipt:EidolithFoldStore.Receipt?) {
        val ok=receipt?.state==EidolithFoldStore.State.WRITE_VERIFIED
        if(ok) verifiedWriteOrdinal=receipt?.matchedWriteOrdinal
        note(if(ok) Event.SAVE_VERIFIED else Event.SAVE_FAILED)
    }

    @Synchronized fun open(receipt:EidolithFoldStore.Receipt?) {
        note(when(receipt?.state) {
            EidolithFoldStore.State.CREATED -> Event.OPEN_NEW
            EidolithFoldStore.State.REOPEN_COMMITTED -> Event.OPEN_COMMITTED
            EidolithFoldStore.State.REOPEN_MATCHED_LAST_WRITE -> {
                restoredWriteOrdinal=receipt.matchedWriteOrdinal
                Event.OPEN_EXACT
            }
            else -> Event.OPEN_FAILED
        })
    }
    @Synchronized fun note(event:Event) {
        val i = event.ordinal
        if (events[i] < Long.MAX_VALUE) events[i]++
    }

    @Synchronized fun json(state:State, pacing:EidolithPlayablePacing.Snapshot,
                               health:EidolithFieldChunkWorkerEndpoint.FoldHealth?):ByteArray {
        fun json(value:Any?):Any = value ?: JSONObject.NULL
        fun bucket(b:EidolithPlayablePacing.Bucket) = JSONObject()
            .put("app_draw_intervals",b.intervals).put("observed_ms",b.observedMs)
            .put("longest_uninterrupted_ms",b.longestMs).put("p50_ms_ceiling",json(b.p50CeilingMs))
            .put("p95_ms_ceiling",json(b.p95CeilingMs)).put("p99_ms_ceiling",json(b.p99CeilingMs))
            .put("max_interval_ns",json(b.maxNs)).put("intervals_over_250ms",b.over250ms)
        val eventObject = JSONObject()
        Event.entries.forEach { eventObject.put(it.name,events[it.ordinal]) }
        val revision = BuildConfig.EIDOLITH_FOLD_SOURCE.takeIf { it.matches(Regex("[0-9a-f]{40}")) }
        return JSONObject().put("schema","eidolith-owner-gameplay-v2")
            .put("source_revision",json(revision))
            .put("package", "com.shamelessabyss.vesperwake.preview.eidolithcandidate")
            .put("android_api",android.os.Build.VERSION.SDK_INT)
            .put("latest_observed_backend",state.name).put("events",eventObject)
            .put("last_verified_write_ordinal",json(verifiedWriteOrdinal))
            .put("last_reopened_matching_write_ordinal",json(restoredWriteOrdinal))
            .put("native_terrain_present",bucket(pacing.native)).put("canvas_terrain_only",bucket(pacing.canvas))
            .put("backend_transitions",pacing.backendTransitions).put("interrupted_segments",pacing.interruptions)
            .put("display_changes",pacing.displayChanges).put("unobserved_gaps_over_1s",pacing.gapsOver1s)
            .put("viewport_width_px",json(pacing.width)).put("viewport_height_px",json(pacing.height))
            .put("last_sampled_display_mode_millihz",json(pacing.refreshMilliHz))
            .put("os_thermal_samples",pacing.thermalSamples).put("os_thermal_initial",json(pacing.firstThermal))
            .put("os_thermal_latest",json(pacing.lastThermal)).put("os_thermal_peak",json(pacing.peakThermal))
            .put("native_status_snapshot",json(health?.let { JSONObject()
                .put("remaining_immutable_reservations",it.immutableReservations)
                .put("endpoint_disabled",it.disabled).put("last_native_status_code",it.nativeStatus) }))
            .put("sampling_cap_reached",pacing.sampleCapReached).put("automatic_upload",false)
            .put("scope","Current gameplay terrain; native terrain may be mixed with Canvas. Observed app redraw intervals, not panel FPS or isolated GPU time. Android thermal severity is not degrees.")
            .toString().toByteArray(Charsets.UTF_8)
    }
}
