// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.content.res.AssetManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Explicitly launched debug qualification; no instrumentation, filesystem writes, or network. */
internal object EidolithInteropQualification {
    enum class Mode(internal val prefix: String, internal val expected: Int, internal val unit: String) {
        EXPORT_SENTINEL("EIDOLITH_ANDROID_AHB_EXPORT", 63, "exact Vulkan-exported pixels"),
        SENTINEL("EIDOLITH_ANDROID_AHB", 63, "exact imported pixels"),
        TERRAIN_COPY("EIDOLITH_ANDROID_TERRAIN_COPY", 147456, "canonical premultiplied RGBA bytes"),
    }
    enum class State { PASS, UNSUPPORTED, FAIL, CANCELLED }
    private class CancelAfterDrain : RuntimeException("Cancelled after safe native retirement.")
    data class Verdict(val state: State, val marker: String, val count: Int, val detail: String?)

    /**
     * Execute on the same serialized worker used to own Vulkan. The caller manages
     * Surface lifecycle; it must remain valid until this method returns. Progress
     * callbacks run on this worker. No extra owner approval or GPU use is implicit.
     */
    fun run(mode: Mode, assets: AssetManager, surface: Surface, onProgress: (String) -> Unit = {}): Verdict =
        runCancellable(mode, assets, surface, { false }, onProgress)

    fun runCancellable(mode: Mode, assets: AssetManager, surface: Surface,
                       isCancelled: () -> Boolean, onProgress: (String) -> Unit = {}): Verdict {
        fun result(state: State, count: Int = 0, detail: String? = null): Verdict {
            val proof = if (state == State.PASS) ": $count ${mode.unit} after producer retirement" else ""
            return Verdict(state, "${mode.prefix}_${state.name}$proof", count, detail)
        }
        fun failed(cause: Throwable): Verdict {
            val primary = (cause.message ?: cause.javaClass.simpleName).replace('\n', ' ').replace('\r', ' ')
            val retirement = cause.suppressed.firstOrNull()?.message?.replace('\n', ' ')?.replace('\r', ' ')
            val detail = if (retirement == null) primary else "$primary. Cleanup: $retirement"
            return result(State.FAIL, detail = detail.take(300))
        }
        if (Looper.myLooper() === Looper.getMainLooper()) {
            return result(State.FAIL, detail = "The hardware-buffer qualification must use its Vulkan worker.")
        }
        if (Build.VERSION.SDK_INT < 29) {
            return result(State.UNSUPPORTED, detail = "Hardware Bitmap interop requires Android 10 or later.")
        }
        return try {
            if (isCancelled()) return result(State.CANCELLED)
            check(surface.isValid) { "The diagnostic display surface is not available." }
            onProgress(if (mode == Mode.TERRAIN_COPY) "Preparing the canonical terrain tiles…" else "Checking Vulkan hardware-buffer capability…")
            val count = qualify(mode, assets, surface, isCancelled, onProgress)
            if (isCancelled()) return result(State.CANCELLED)
            when {
                count == 0 -> result(State.UNSUPPORTED,
                    detail = "This device does not expose the required Vulkan Android hardware-buffer configuration.")
                count == mode.expected -> result(State.PASS, count)
                else -> result(State.FAIL, detail = "Only $count of ${mode.expected} comparison units were verified.")
            }
        } catch (cause: CancelAfterDrain) {
            if (cause.suppressed.isEmpty()) result(State.CANCELLED, detail = cause.message) else failed(cause)
        } catch (cause: Exception) {
            if (cause is InterruptedException) Thread.currentThread().interrupt()
            failed(cause)
        } catch (cause: LinkageError) {
            failed(cause)
        }
    }

    private fun qualify(mode: Mode, assets: AssetManager, surface: Surface, isCancelled: () -> Boolean,
                        onProgress: (String) -> Unit): Int {
        val tiles = if (mode == Mode.TERRAIN_COPY) terrainCopyWitnessDescriptors() else null
        val bank = if (mode == Mode.TERRAIN_COPY) EidolithTerrainTileBank.prepare(assets).pixels() else null
        if (isCancelled()) throw CancelAfterDrain()
        val started = if (bank != null && tiles != null) {
            check(bank.isReadOnly && bank.isDirect && bank.position() == 0 &&
                bank.remaining() == EidolithTerrainTileBank.BYTE_COUNT)
            // Ensure even a wrong *last* descriptor is rejected before native admission.
            val invalid = tiles.copyOf().apply { this[lastIndex] = 240 }
            check(EidolithAhbBridge.nativeBeginTerrain(surface, bank, invalid) == -3)
            check(EidolithAhbBridge.nativeEnd()) { "Bad descriptors acquired a native ticket" }
            EidolithAhbBridge.nativeBeginTerrain(surface, bank, tiles)
        } else if (mode == Mode.EXPORT_SENTINEL) EidolithAhbBridge.nativeBeginExportSmoke(surface)
        else EidolithAhbBridge.nativeBegin(surface)
        when (started) {
            0 -> return 0
            1 -> Unit
            -2 -> error("Android buffer witness could not initialize its WSI prerequisite")
            -3 -> error("Validated terrain descriptor rejected by native producer")
            else -> error("Android buffer producer failed after capability selection")
        }
        var ownerOpen = true
        var primary: Throwable? = null
        fun endOwner() {
            val retired = EidolithAhbBridge.nativeEnd()
            ownerOpen = false
            check(retired) { "Timed-out Vulkan work quarantined until this diagnostic process exits" }
        }
        try {
            onProgress("Waiting for the submitted GPU work…")
            val foreignEnd = FutureTask<Boolean> { EidolithAhbBridge.nativeEnd() }
            Thread(foreignEnd, "eidolith-witness-foreign-close").apply {
                isDaemon = true
                start()
            }
            check(!foreignEnd.get(1, TimeUnit.SECONDS)) { "Foreign thread unexpectedly ended the active owner" }
            val deadline = SystemClock.uptimeMillis() + 1_200
            while (true) {
                when (EidolithAhbBridge.nativePoll()) {
                    0 -> check(SystemClock.uptimeMillis() < deadline) { "Buffer fence timed out" }
                    1 -> break
                    else -> error("Buffer fence failed")
                }
                SystemClock.sleep(3)
            }
            if (isCancelled()) throw CancelAfterDrain() // matching fence is complete; finally retires
            return checkNotNull(EidolithAhbBridge.nativeTake()).use { javaLease ->
                val duplicate = EidolithAhbBridge.nativeTake()
                if (duplicate != null) {
                    if (duplicate !== javaLease) duplicate.close()
                    error("Published a second Java lease")
                }
                endOwner()
                // Only Java's independent native reference survives. Validate
                // readback after that retirement, not on the native source.
                onProgress("Checking every output value after native retirement…")
                if (bank != null && tiles != null) qualifyTerrainCopyWitness(javaLease, bank, tiles)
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
}
