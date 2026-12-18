// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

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
        var capture: EidolithPacingCapture? = null
        var selectedIdentity: String? = null
        val displayManager=checkNotNull(target.getSystemService(DisplayManager::class.java))
        var expectedDisplay:DisplayWitness?=null
        val routeHash = MessageDigest.getInstance("SHA-256").digest(routeBytes.array()).hex()
        val incomplete = mutableListOf<String>()
        listOf(REFERENCE, CANDIDATE, CANDIDATE, REFERENCE).forEachIndexed { index, variant ->
            check(power.currentThermalStatus == thermal) { "Thermal status changed before run $index" }
            checkpoint(runner,index,variant,"starting")
            val activity = runner.startActivitySync(
                Intent(target, EidolithStrataFixtureActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ) as EidolithStrataFixtureActivity
            val output = ByteBuffer.allocateDirect(EidolithJniLab.MAX_OUTPUT_BYTES)
            val stop = CountDownLatch(1)
            val closed = CountDownLatch(1)
            val workerEntered = AtomicBoolean()
            val phase = AtomicReference("awaiting the focused test pane")
            var result: Result<List<EidolithStrataFixtureActivity.Observation>>? = null
            var ownsSession = false // Only touched by the fixture worker.
            var run: EidolithPacingCapture.Run? = null
            var packet: ByteBuffer? = null
            var firstSize = 0
            val nativeTimes = LongArray(4)
            val dispatches = LongArray(offsets.size) { -1L }
            var primaryFailure:Throwable?=null
            var registered=false
            var fromDisplay:DisplayWitness?=null
            var finalDisplay:DisplayWitness?=null
            var changedDisplay:DisplayWitness?=null
            var lostDisplay=false
            var measuring=false // Only the Android owner thread toggles this.
            val displayUpdates=object:DisplayManager.DisplayListener {
                override fun onDisplayAdded(id:Int)=Unit
                override fun onDisplayRemoved(id:Int) {
                    if(measuring && id==fromDisplay?.id) lostDisplay=true
                }
                override fun onDisplayChanged(id:Int) {
                    val from=fromDisplay ?: return
                    if(measuring && id==from.id) {
                        val nowDisplay=displayWitness(activity)
                        if(nowDisplay==null) lostDisplay=true
                        else if(nowDisplay!=from && changedDisplay==null) changedDisplay=nowDisplay
                    }
                }
            }
            try {
                val before=awaitStableDisplay(runner,activity)
                val prior=expectedDisplay
                if(prior==null) expectedDisplay=before
                check(prior==null || before==prior) { "Display mode before run $index changed: $prior -> $before" }
                checkpoint(runner,index,variant,"display-${before.id}-mode-${before.mode}-effective-${before.effectiveMilliHz}-nominal-${before.nominalMilliHz}")
                checkpoint(runner,index,variant,"arming")
                onAndroidOwner(runner) {
                    check(displayWitness(activity)==before) { "Display mode was not stable when arming run $index" }
                    fromDisplay=before
                    displayManager.registerDisplayListener(displayUpdates,Handler(Looper.getMainLooper()))
                    registered=true
                    measuring=true
                    activity.beginObservationSeries(offsets.size, { pane, slot, surface ->
                        check(pane == 1)
                        workerEntered.set(true)
                        if (slot == 0) {
                            phase.set("opening the Vulkan session")
                            val status = EidolithStrataPresentation.openSession(surface, shader)
                            check(status == "Vulkan session ready") { status }
                            ownsSession = true
                            val identity = checkNotNull(EidolithStrataPresentation.sessionIdentity()) {
                                "The live Vulkan session did not supply its configuration"
                            }
                            check(Regex("vkws1:[0-9a-f]{88}").matches(identity))
                            check(identity.substring(78,86).toInt(16) == FRAME_SIDE &&
                                identity.substring(86,94).toInt(16) == FRAME_SIDE) {
                                "Live swapchain dimensions disagree with the pacing viewport"
                            }
                            firstSize = EidolithJniLab.prepare(material.duplicate(), output)
                            check(firstSize in 34..EidolithJniLab.MAX_OUTPUT_BYTES)
                            packet = output.asReadOnlyBuffer().apply { limit(firstSize) }
                            val experiment = capture ?: EidolithPacingCapture(
                                REFERENCE, CANDIDATE,
                                EidolithPacingCapture.Context(
                                    buildHash, routeHash, materialHash,
                                    label("${Build.MODEL} API ${Build.VERSION.SDK_INT}"),
                                    identity, "serial TextureView",
                                    "android-thermal-$thermal", FRAME_SIDE, FRAME_SIDE, before.effectiveMilliHz,
                                ),
                                WARMUP, SAMPLES, PERIOD_NS, offsets,
                            ).also { selectedIdentity = identity; capture = it }
                            check(identity == selectedIdentity) { "Selected Vulkan configuration changed during comparison" }
                            run = experiment.openRun(variant, now() + 30_000_000L, steadyState = true, readback = false)
                        }
                        val current = checkNotNull(run)
                        phase.set("preparing slot $slot")
                        waitUntil(current.scheduledAt(slot))
                        current.record(slot, EidolithPacingCapture.Stage.START, now())
                        if (variant == REFERENCE) {
                            check(EidolithJniLab.prepare(material.duplicate(), output) == firstSize) {
                                "Repeated preparation changed the immutable frame length"
                            }
                        }
                        current.record(slot, EidolithPacingCapture.Stage.PREPARED, now())
                        val point = route[slot % route.size].origin
                        nativeTimes.fill(-1L)
                        phase.set("submitting slot $slot")
                        // Common BOOTTIME observation at JNI handoff, not the
                        // unrelated absolute native steady_clock timestamps.
                        val dispatch = now()
                        dispatches[slot] = dispatch
                        current.record(slot, EidolithPacingCapture.Stage.SUBMITTED, dispatch)
                        val outcome = EidolithStrataPresentation.presentTiming(
                            nativeTimes, checkNotNull(packet), point.left, point.top,
                        )
                        val returned = now()
                        check(outcome == "Vulkan timing queued") { outcome }
                        check(nativeTimes[0] > 0 && nativeTimes.asList().zipWithNext().all { it.first <= it.second }) {
                            "Native timing evidence absent or inverted"
                        }
                        // JNI returns after observing the fence in native code.
                        current.record(slot, EidolithPacingCapture.Stage.GPU_FENCE_OBSERVED, returned)
                        phase.set("slot $slot queued; waiting for changed texture token")
                    }, {
                        try {
                            if (ownsSession) EidolithStrataPresentation.closeSession()
                        } finally {
                            closed.countDown()
                        }
                    }, onLastObservation={
                        finalDisplay=displayWitness(activity)
                        measuring=false
                    }) { outcome ->
                        measuring=false
                        result=outcome
                        stop.countDown()
                    }
                }
                val accepted = if (stop.await(15, TimeUnit.SECONDS) && result?.isSuccess == true) {
                    checkNotNull(result).getOrThrow()
                } else {
                    var snapshot = "window snapshot unavailable"
                    var retained = emptyList<EidolithStrataFixtureActivity.Observation>()
                    onAndroidOwner(runner) {
                        snapshot = activity.describeObservationProgress()
                        retained = activity.abortObservationSeries()
                    }
                    incomplete += "run $index: ${phase.get()}; $snapshot; " +
                        (result?.exceptionOrNull()?.message ?: "timed out")
                    retained
                }
                check(workerEntered.get() && closed.await(5, TimeUnit.SECONDS)) {
                    "The no-readback worker did not enter or retire for run $index; " +
                        incomplete.lastOrNull().orEmpty()
                }
                val current = checkNotNull(run) { "No valid timed session for run $index" }
                for ((pane, slot, _, observed) in accepted) {
                    check(pane == 1 && slot in offsets.indices)
                    // A malformed, stale, or pre-dispatch callback cannot be
                    // converted into an observation. Keep the missing slot.
                    if (observed == null || dispatches[slot] < 0L || observed < dispatches[slot]) {
                        incomplete += "run $index slot $slot: no post-JNI-handoff consumer timestamp"
                    } else {
                        current.record(slot, EidolithPacingCapture.Stage.TEXTURE_CONSUMED, observed)
                    }
                }
                waitUntil(current.scheduledAt(offsets.lastIndex))
                current.finish(now())
                // Record the actual matched cohort before rejecting any change.
                // The normal JSON remains a strict full ABBA, never partial.
                checkpoint(runner,index,variant,"display-end-${finalDisplay?.effectiveMilliHz}-mode-${finalDisplay?.mode}")
                check(finalDisplay==before && changedDisplay==null && !lostDisplay) {
                    "Measured display mismatch for run $index: start=$before end=$finalDisplay change=$changedDisplay lost=$lostDisplay"
                }
                check(power.currentThermalStatus == thermal) { "Thermal status changed during run $index" }
                checkpoint(runner,index,variant,"retiring-window")
            } catch(failure:Throwable) {
                primaryFailure=failure
                throw failure
            } finally {
                try {
                    onAndroidOwner(runner) {
                        measuring=false
                        if(registered) displayManager.unregisterDisplayListener(displayUpdates)
                    }
                    finishAndAwaitWindow(runner,activity)
                    checkpoint(runner,index,variant,"window-retired")
                } catch(retirement:Throwable) {
                    val primary=primaryFailure
                    if(primary==null) throw retirement
                    primary.addSuppressed(retirement)
                }
            }
        }
        traceFile.writeText(checkNotNull(capture).toJson())
        check(incomplete.isEmpty()) { "Partial pacing trace saved: ${incomplete.joinToString()}" }
        return "EIDOLITH_MATCHED_NO_READBACK_TRACE: $TRACE_NAME; build-sha256=$buildHash; 4 runs; 24 measured slots; no FrameTimeline"
    }

    private fun checkpoint(runner:Instrumentation,index:Int,variant:String,stage:String) {
        runner.sendStatus(1,Bundle().apply { putString("stage","eidolith-pacing-${index}-${variant}-${stage}") })
    }

    private fun finishAndAwaitWindow(runner:Instrumentation,activity:Activity) {
        var retired=false
        lateinit var decor:android.view.View
        runner.runOnMainSync {
            decor=activity.window.decorView
            activity.finish()
        }
        val deadline=now()+5_000_000_000L
        while(now()<deadline) {
            runner.runOnMainSync {
                retired=activity.isDestroyed && !decor.isAttachedToWindow
            }
            if(retired) return
            SystemClock.sleep(20)
        }
        error("Pacing fixture window did not detach after Activity.finish")
    }

    private data class DisplayWitness(val id:Int,val mode:Int,val effectiveMilliHz:Int,val nominalMilliHz:Int)

    private fun displayWitness(activity:Activity):DisplayWitness? {
        val d=activity.display ?: return null
        if(!d.isValid) return null
        val m=d.mode
        val hz=d.refreshRate
        val nominalHz=m.refreshRate
        if(!hz.isFinite() || !nominalHz.isFinite()) return null
        val effective=(hz*1000f).toInt()
        val nominal=(nominalHz*1000f).toInt()
        return if(effective>0 && nominal>0) DisplayWitness(d.displayId,m.modeId,effective,nominal) else null
    }

    private fun awaitStableDisplay(runner:Instrumentation,activity:Activity):DisplayWitness {
        val deadline=now()+4_000_000_000L
        var last:DisplayWitness?=null
        var matching=0
        while(now()<deadline) {
            val sample=onAndroidOwner(runner) {
                if(activity.hasWindowFocus() && activity.window.decorView.isAttachedToWindow) displayWitness(activity) else null
            }
            if(sample!=null && sample==last) {
                if(++matching>=4) return sample
            } else matching=if(sample==null) 0 else 1
            last=sample
            SystemClock.sleep(70)
        }
        error("No stable focused display mode for pacing: last=$last")
    }

    /** Android's SyncRunnable does not propagate exceptions back to Instrumentation. */
    private fun <T> onAndroidOwner(runner:Instrumentation,action:()->T):T {
        val outcome=AtomicReference<Result<T>>()
        runner.runOnMainSync { outcome.set(runCatching(action)) }
        return checkNotNull(outcome.get()).getOrThrow()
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
