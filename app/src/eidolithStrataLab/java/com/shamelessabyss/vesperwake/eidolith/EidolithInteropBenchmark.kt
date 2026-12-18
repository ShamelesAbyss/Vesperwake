// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.content.res.AssetManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank
import com.shamelessabyss.vesperwake.eidolith.EidolithInteropQualification.State

/** Explicit, bounded shader-free Vulkan terrain-copy workload. Not a game FPS test. */
internal object EidolithInteropBenchmark {
    private const val BUDGET_MS = 3_500L
    private const val FENCE_MS = 500L
    private const val DRAIN_MS = 350L
    private const val WARMUPS = 2
    private const val MAX_SAMPLES = 48
    private const val MIN_SAMPLES = 6
    const val TIMING_DESCRIPTION = "Submit-return to observed Vulkan fence (includes driver/poll scheduling; not GPU timestamps or FPS)."

    data class Report(
        val state: State,
        val marker: String,
        val sampleCount: Int,
        val warmupCount: Int,
        val timeouts: Int,
        val setupNanos: Long,
        val fenceP50Nanos: Long?, val fenceP95Nanos: Long?, val fenceP99Nanos: Long?,
        val jobP50Nanos: Long?, val jobP95Nanos: Long?, val jobP99Nanos: Long?,
        val detail: String?,
        val context: String?,
    )

    fun run(assets: AssetManager, surface: Surface, isCancelled: () -> Boolean = { false },
            onProgress: (String) -> Unit = {}): Report {
        val fences = ArrayList<Long>(MAX_SAMPLES)
        val jobs = ArrayList<Long>(MAX_SAMPLES)
        var setupNanos = 0L
        var timeouts = 0
        var warmups = 0
        var opened = false
        var status = State.FAIL
        var detail: String? = null
        var context: String? = null
        fun report(): Report {
            val suffix = if (status == State.PASS) "COMPLETE" else status.name
            val fs = fences.sorted()
            val js = jobs.sorted()
            return Report(status, "EIDOLITH_ANDROID_TERRAIN_BENCHMARK_$suffix", fs.size, warmups, timeouts, setupNanos,
                quantile(fs, 50), quantile(fs, 95), quantile(fs, 99),
                quantile(js, 50), quantile(js, 95), quantile(js, 99), detail, context)
        }
        fun shortFailure(cause: Throwable) =
            (cause.message ?: cause.javaClass.simpleName).replace('\n', ' ').replace('\r', ' ').take(240)
        if (Looper.myLooper() === Looper.getMainLooper()) {
            detail = "The benchmark must run on the dedicated Vulkan worker."
            return report()
        }
        if (Build.VERSION.SDK_INT < 29) {
            status = State.UNSUPPORTED
            detail = "This diagnostic requires Android 10 or later."
            return report()
        }
        if (isCancelled()) {
            status = State.CANCELLED
            return report()
        }
        val overallDeadline = SystemClock.uptimeMillis() + BUDGET_MS
        val startedSetup = SystemClock.elapsedRealtimeNanos()
        try {
            check(surface.isValid) { "The diagnostic display surface is not available." }
            onProgress("Building the canonical terrain bank and Vulkan context…")
            val bank = EidolithTerrainTileBank.prepare(assets).pixels()
            check(bank.isReadOnly && bank.isDirect && bank.position() == 0 &&
                bank.remaining() == EidolithTerrainTileBank.BYTE_COUNT)
            if (isCancelled()) {
                status = State.CANCELLED
            } else when (EidolithAhbBridge.nativeBenchOpen(surface)) {
                0 -> {
                    status = State.UNSUPPORTED
                    detail = "No compatible Vulkan Android buffer renderer is available."
                }
                1 -> {
                    opened = true
                    setupNanos = SystemClock.elapsedRealtimeNanos() - startedSetup
                    context = EidolithAhbBridge.nativeBenchDescribe()
                    val basis = terrainCopyWitnessDescriptors()
                    val descriptors = basis.copyOf()
                    val nativeFenceNs = LongArray(1)
                    var submissions = 0
                    var cancelledDuringJob = false
                    var unsupported = false
                    var deviceLost = false
                    while (fences.size < MAX_SAMPLES && !isCancelled() && SystemClock.uptimeMillis() < overallDeadline) {
                        for (i in descriptors.indices) descriptors[i] =
                            if (basis[i] < 0) -1 else (basis[i] + 19 * submissions) % 240
                        if (submissions == 0) onProgress("Warming the GPU and uploading the atlas once…")
                        if (submissions == WARMUPS) onProgress("Measuring fenced terrain copies without CPU readback…")
                        val start = SystemClock.elapsedRealtimeNanos()
                        val accepted = EidolithAhbBridge.nativeBenchSubmit(if (submissions == 0) bank else null, descriptors)
                        if (accepted == 0) { unsupported = true; break }
                        if (accepted == -3) { opened = false; deviceLost = true; break }
                        check(accepted == 1) { "Vulkan terrain submission failed." }
                        submissions++
                        val deadline = minOf(overallDeadline, SystemClock.uptimeMillis() + FENCE_MS)
                        var observed = false
                        do {
                            cancelledDuringJob = cancelledDuringJob || isCancelled()
                            val result = EidolithAhbBridge.nativeBenchPoll(nativeFenceNs)
                            if (result == -3) { opened = false; deviceLost = true; break }
                            check(result == 0 || result == 1) { "Vulkan fence query failed." }
                            if (result == 1) { observed = true; break }
                            if (SystemClock.uptimeMillis() >= deadline) break
                            SystemClock.sleep(1)
                        } while (true)
                        if (deviceLost) break
                        if (!observed) { timeouts++; break }
                        if (cancelledDuringJob) break
                        val job = SystemClock.elapsedRealtimeNanos() - start
                        check(nativeFenceNs[0] >= 0 && job >= nativeFenceNs[0])
                        if (submissions <= WARMUPS) warmups++
                        else {
                            fences += nativeFenceNs[0]
                            jobs += job
                        }
                    }
                    status = when {
                        deviceLost || timeouts != 0 -> State.FAIL
                        cancelledDuringJob || isCancelled() -> State.CANCELLED
                        unsupported -> State.UNSUPPORTED
                        fences.size < MIN_SAMPLES -> State.FAIL
                        else -> State.PASS
                    }
                    detail = when {
                        deviceLost -> "GPU device lost; this diagnostic renderer was quarantined."
                        timeouts > 0 -> "A submitted terrain copy did not signal by the workload deadline."
                        status == State.CANCELLED -> "Stopped submitting work; pending Vulkan work is retired before reporting."
                        unsupported -> "The physical device does not support the required RGBA terrain transfer configuration."
                        status == State.FAIL -> "Fewer than $MIN_SAMPLES completed samples fit within the workload budget."
                        else -> "Two warmups excluded. Same Vulkan device and source atlas for all samples. $TIMING_DESCRIPTION"
                    }
                }
                else -> detail = "Unable to initialize the Vulkan benchmark."
            }
        } catch (cause: Exception) {
            if (cause is InterruptedException) Thread.currentThread().interrupt()
            status = State.FAIL
            detail = shortFailure(cause)
        } catch (cause: LinkageError) {
            status = State.FAIL
            detail = shortFailure(cause)
        } finally {
            if (setupNanos == 0L) setupNanos = SystemClock.elapsedRealtimeNanos() - startedSetup
            if (opened) {
                try {
                    val until = SystemClock.uptimeMillis() + DRAIN_MS
                    var closed: Int
                    do {
                        closed = EidolithAhbBridge.nativeBenchClose(false)
                        if (closed != 0 || SystemClock.uptimeMillis() >= until) break
                        SystemClock.sleep(2)
                    } while (true)
                    if (closed == 0) {
                        EidolithAhbBridge.nativeBenchClose(true)
                        status = State.FAIL
                        detail = listOfNotNull(detail, "An unfinished Vulkan job was quarantined until app exit.").joinToString(" ")
                    } else if (closed != 1) {
                        status = State.FAIL
                        detail = listOfNotNull(detail, "Vulkan cleanup reported a failure.").joinToString(" ")
                    }
                } catch (cause: Exception) {
                    status = State.FAIL
                    detail = listOfNotNull(detail, shortFailure(cause)).joinToString(" ")
                } catch (cause: LinkageError) {
                    status = State.FAIL
                    detail = listOfNotNull(detail, shortFailure(cause)).joinToString(" ")
                }
            }
        }
        return report()
    }

    internal fun quantile(sorted: List<Long>, percentile: Int): Long? {
        require(percentile in 1..100)
        if (sorted.isEmpty()) return null
        val rank = (sorted.size * percentile + 99) / 100
        return sorted[rank - 1]
    }
}
