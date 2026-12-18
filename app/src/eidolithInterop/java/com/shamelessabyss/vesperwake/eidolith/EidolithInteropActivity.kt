// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.shamelessabyss.vesperwake.BuildConfig
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

private const val EXPORT_REQUEST=5927
private const val SOFTWARE_WINDOW_MS=8_000L
private const val NATIVE_WATCHDOG_MS=45_000L
internal const val EIDOLITH_INTEROP_PACKAGE="com.shamelessabyss.vesperwake.preview.interop"

/** Internal only. The report protocol cannot carry file paths, raw driver logs, or identifiers. */
internal interface EidolithInteropScreenDriver:AutoCloseable {
    val scene:View
    /** All callbacks may be called from the worker; the Activity marshals them to its owner. */
    fun start(observer:EidolithInteropScreenObserver)
    /** Must withdraw work without waiting on the UI thread. */
    fun cancel()
}

internal interface EidolithInteropScreenObserver {
    fun update(check:EidolithInteropCheck,state:EidolithInteropState,explanation:EidolithInteropExplanation=
        EidolithInteropExplanation.NONE,count:Int?=null)
    fun benchmarkStarted()
    fun benchmarkFinished(report:EidolithInteropBenchmark.Report)
    fun benchmarkUnavailable()
    fun surfaceInterrupted()
    fun finished()
}

internal enum class EidolithInteropCheck(val title:String) {
    NATIVE_BUFFER("1. GPU buffer"),
    TERRAIN_COPY("2. Terrain copy"),
}

internal enum class EidolithInteropState(val title:String) {
    WAITING("Not run"), RUNNING("Checking…"), PASSED("Passed"),
    NOT_SUPPORTED("Not supported"), FAILED("Failed"), CANCELLED("Cancelled"), SKIPPED("Not run"),
}

internal enum class EidolithInteropExplanation(val text:String) {
    NONE(""),
    IMMUTABLE_BUFFER_READY("Vulkan produced an immutable image Android could import."),
    TERRAIN_COPY_MATCHED("The imported terrain matched its reference pixels exactly."),
    NO_COMPATIBLE_DEVICE("The required Vulkan buffer support was unavailable."),
    NO_QUALIFIED_IMAGE("A qualified image did not reach the view."),
    DEADLINE_EXPIRED("The check did not finish in its time limit."),
    SCENE_NOT_READY("The isolated graphics surface is not ready. Try again in a moment."),
    PREVIOUS_RUN_DRAINING("The previous run is safely releasing its graphics resources. Try again in a moment."),
    DEVICE_LOST("The graphics device stopped responding."),
    EARLIER_CHECK_STOPPED("An earlier check stopped this one from running."),
    PREVIEW_UNAVAILABLE("This build does not include a working diagnostic driver."),
    INTERRUPTED("The check stopped when this screen went into the background."),
}

class EidolithInteropActivity:Activity() {
    private data class Reading(val state:EidolithInteropState,
                               val reason:EidolithInteropExplanation=EidolithInteropExplanation.NONE,
                               val count:Int?=null)

    private val ui=Handler(Looper.getMainLooper())
    private val readings=Array(EidolithInteropCheck.entries.size) { Reading(EidolithInteropState.WAITING) }
    private val rows=ArrayList<TextView>(EidolithInteropCheck.entries.size)
    private var driver:EidolithInteropScreenDriver?=null
    private lateinit var run:Button
    private lateinit var copy:Button
    private lateinit var progress:TextView
    private lateinit var export:Button
    private lateinit var scroll:ScrollView
    private lateinit var viewport:FrameLayout
    private lateinit var pacing:EidolithPacingPanel
    private lateinit var benchmark:TextView
    private val sectionViews=ArrayList<TextView>()
    private val sections=listOf("Software frame pacing","Memory","Thermal","Stability")
    private var telemetry:EidolithDiagnosticTelemetry?=null
    private var finishingTelemetry:EidolithDiagnosticTelemetry?=null
    private var reportWatchdog:Runnable?=null
    private var nativeBenchmark:JSONObject?=null
    private var softwareTelemetry=JSONObject()
    private var latestReport:JSONObject?=null
    private var exportWorker:java.util.concurrent.ExecutorService?=null
    private var exportInFlight=false
    private var nativeWatchdog:Runnable?=null
    private var softwareFinish:Runnable?=null
    private var stopReason:String?=null
    private var generation=0L
    private var running=false

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        if(!BuildConfig.DEBUG || packageName!=EIDOLITH_INTEROP_PACKAGE) { finish(); return }

        val stack=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(28),dp(20),dp(28))
        }
        scroll=ScrollView(this).apply {
            isFillViewport=true
            setBackgroundColor(0xff16121f.toInt())
            addView(stack)
        }
        stack.addView(text("EIDOLITH renderer checks",24f,Color.WHITE))
        stack.addView(text("A standalone graphics diagnostic, not a playable game.",16f,0xffe5d7f0.toInt(),10))
        stack.addView(text("No account or network is required. This preview does not read or change your game saves.",
            15f,0xffe5d7f0.toInt(),8))
        progress=text("Ready to run on this device.",17f,0xfff6dc9c.toInt(),20)
        progress.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        stack.addView(progress)
        run=Button(this).apply {
            text="Run checks"
            minHeight=dp(48)
            setOnClickListener { if(running) abortChecks("Stopped by you.") else startChecks() }
        }
        stack.addView(run,rowParams(8))
        for(check in EidolithInteropCheck.entries) {
            val view=text(check.title,16f,Color.WHITE,8)
            rows.add(view)
            stack.addView(view)
            refresh(check)
        }

        viewport=FrameLayout(this).apply { setBackgroundColor(0xff0e0c15.toInt()) }
        stack.addView(viewport,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(192)).apply {
            topMargin=dp(16)
        })
        viewport.contentDescription="Renderer diagnostic preview"
        pacing=EidolithPacingPanel(this).apply { visibility=View.GONE }
        benchmark=text("GPU benchmark\nUnmeasured.",16f,Color.WHITE,12)
        stack.addView(benchmark)
        for(section in sections) {
            val heading=text("$section\nUnmeasured.",16f,Color.WHITE,12)
            sectionViews.add(heading)
            stack.addView(heading)
        }
        copy=Button(this).apply {
            text="Copy results"
            minHeight=dp(48)
            isEnabled=false
            setOnClickListener { copyReadout() }
        }
        stack.addView(copy,rowParams(8))
        export=Button(this).apply {
            text="Export report"
            minHeight=dp(48)
            isEnabled=false
            setOnClickListener { chooseReportDestination() }
        }
        stack.addView(export,rowParams(8))
        stack.addView(text("The local report includes your device model, Android version, build revision and measured results.",
            14f,0xffe5d7f0.toInt(),8))
        stack.addView(text("The preview surface can stay dark. Sustained thermal behavior, game playback and frame rate need separate testing.",
            14f,0xffe5d7f0.toInt(),10))
        setContentView(scroll)
        driver=try { EidolithInteropTextureDriver(this) }
            catch(_:LinkageError) { null }
            catch(_:RuntimeException) { null }
        driver?.let {
            if(it.scene.parent==null) viewport.addView(it.scene,FrameLayout.LayoutParams(-1,-1))
            else {
                stopDriver(it)
                driver=null
            }
        }
        viewport.addView(pacing,FrameLayout.LayoutParams(-1,-1))
        restoreReadout(savedInstanceState)
    }

    private fun startChecks() {
        if(running) return
        val backend=driver
        if(backend==null) {
            readings[EidolithInteropCheck.NATIVE_BUFFER.ordinal]=Reading(EidolithInteropState.FAILED,
                EidolithInteropExplanation.PREVIEW_UNAVAILABLE)
            finishChecks()
            run.isEnabled=false
            return
        }
        // Owner state first: a synchronous early outcome is valid.
        for(check in EidolithInteropCheck.entries) {
            readings[check.ordinal]=Reading(EidolithInteropState.WAITING)
            refresh(check)
        }
        val current=++generation
        running=true
        stopReason=null
        nativeBenchmark=null
        softwareTelemetry=JSONObject()
        latestReport=null
        benchmark.text="GPU benchmark\nUnmeasured."
        for(i in sections.indices) sectionViews[i].text="${sections[i]}\nUnmeasured."
        run.text="Abort checks"
        copy.isEnabled=false
        export.isEnabled=false
        progress.text="Running local renderer checks…"
        driver?.scene?.visibility=View.VISIBLE
        pacing.visibility=View.GONE
        nativeWatchdog=Runnable {
            if(running && current==generation) abortChecks("The graphics check took too long. Native resources are being retired.")
        }.also { ui.postDelayed(it,NATIVE_WATCHDOG_MS) }
        val observer=object:EidolithInteropScreenObserver {
            override fun update(check:EidolithInteropCheck,state:EidolithInteropState,
                                explanation:EidolithInteropExplanation,count:Int?) {
                ui.post {
                    if(!running || generation!=current || isDestroyed) return@post
                    val prior=readings[check.ordinal].state
                    if(prior!=EidolithInteropState.WAITING && prior!=EidolithInteropState.RUNNING) return@post
                    readings[check.ordinal]=Reading(state,explanation,count?.coerceIn(0,1_000_000))
                    refresh(check)
                    if(state==EidolithInteropState.RUNNING) progress.text=check.title
                }
            }
            override fun benchmarkStarted() {
                ui.post {
                    if(running && generation==current && !isDestroyed)
                        benchmark.text="GPU benchmark\nRunning bounded Vulkan terrain jobs…"
                }
            }
            override fun benchmarkFinished(report:EidolithInteropBenchmark.Report) {
                ui.post {
                    if(running && generation==current && !isDestroyed) showBenchmark(report)
                }
            }
            override fun benchmarkUnavailable() {
                ui.post {
                    if(running && generation==current && !isDestroyed)
                        benchmark.text="GPU benchmark\nUnmeasured: the native workload was unavailable."
                }
            }
            override fun surfaceInterrupted() {
                ui.post {
                    if(running && generation==current && !isDestroyed && finishingTelemetry==null)
                        abortChecks("The graphics surface changed. Run again for a single-layout measurement.")
                }
            }
            override fun finished() {
                ui.post {
                    if(running && generation==current && !isDestroyed) startPacingWindow(current)
                }
            }
        }
        val health=EidolithDiagnosticTelemetry(this,onThermalStop={
            ui.post { if(running && generation==current && finishingTelemetry==null)
                abortChecks("Stopped because Android reported high thermal pressure.") }
        })
        try { health.start(); telemetry=health }
        catch(_:RuntimeException) { health.close() }
        try { backend.start(observer) }
        catch(_:LinkageError) { startFailed() }
        catch(_:RuntimeException) { startFailed() }
    }

    private fun startFailed() {
        try { driver?.cancel() }
        catch(_:LinkageError) {}
        catch(_:RuntimeException) {}
        readings[EidolithInteropCheck.NATIVE_BUFFER.ordinal]=Reading(
            EidolithInteropState.FAILED,EidolithInteropExplanation.PREVIEW_UNAVAILABLE)
        collectTelemetry()
    }

    private fun finishChecks() {
        running=false
        nativeWatchdog?.let(ui::removeCallbacks); nativeWatchdog=null
        softwareFinish?.let(ui::removeCallbacks); softwareFinish=null
        reportWatchdog?.let(ui::removeCallbacks); reportWatchdog=null
        pacing.running=false
        pacing.visibility=View.GONE
        driver?.scene?.visibility=View.VISIBLE
        for(check in EidolithInteropCheck.entries) {
            val value=readings[check.ordinal]
            if(value.state==EidolithInteropState.WAITING || value.state==EidolithInteropState.RUNNING)
                readings[check.ordinal]=Reading(EidolithInteropState.SKIPPED,EidolithInteropExplanation.EARLIER_CHECK_STOPPED)
            refresh(check)
        }
        progress.text=summary()
        run.text="Run checks again"
        run.isEnabled=driver!=null
        latestReport=makeReport()
        copy.text="Copy results"
        copy.isEnabled=true
        export.isEnabled=!exportInFlight
    }


    private fun startPacingWindow(current:Long) {
        nativeWatchdog?.let(ui::removeCallbacks); nativeWatchdog=null
        progress.text="Measuring a short synthetic Android animation…"
        driver?.scene?.visibility=View.INVISIBLE
        pacing.visibility=View.VISIBLE
        scroll.post { if(running && generation==current) scroll.smoothScrollTo(0,viewport.top) }
        try {
            telemetry?.beginPacing()
            pacing.running=true
        } catch(_:RuntimeException) {
            stopReason="Android pacing telemetry was unavailable."
            collectTelemetry()
            return
        }
        softwareFinish=Runnable {
            if(!running || generation!=current) return@Runnable
            softwareFinish=null
            collectTelemetry()
        }.also { ui.postDelayed(it,SOFTWARE_WINDOW_MS) }
    }

    private fun collectTelemetry() {
        if(finishingTelemetry!=null) return
        pacing.running=false
        val reading=telemetry
        telemetry=null
        if(reading==null) { finishChecks(); return }
        val current=generation
        finishingTelemetry=reading
        run.isEnabled=false
        reportWatchdog=Runnable {
            if(finishingTelemetry===reading && generation==current) {
                finishingTelemetry=null
                reading.close()
                if(stopReason==null) stopReason="Health and pacing results did not return in time."
                finishChecks()
            }
        }.also { ui.postDelayed(it,4_000L) }
        try {
            reading.stop { data ->
                if(finishingTelemetry!==reading || generation!=current || isDestroyed) return@stop
                finishingTelemetry=null
                softwareTelemetry=data
                displayTelemetry(data)
                finishChecks()
            }
        } catch(_:RuntimeException) {
            finishingTelemetry=null
            reading.close()
            if(stopReason==null) stopReason="Android telemetry was unavailable."
            finishChecks()
        }
    }

    private fun abortChecks(message:String) {
        generation++
        stopReason=message
        try { driver?.cancel() }
        catch(_:LinkageError) {}
        catch(_:RuntimeException) {}
        for(check in EidolithInteropCheck.entries) {
            val state=readings[check.ordinal].state
            if(state==EidolithInteropState.WAITING || state==EidolithInteropState.RUNNING)
                readings[check.ordinal]=Reading(EidolithInteropState.CANCELLED,EidolithInteropExplanation.INTERRUPTED)
        }
        if(nativeBenchmark==null) benchmark.text="GPU benchmark\nUnmeasured: run interrupted."
        collectTelemetry()
    }

    private fun showBenchmark(report:EidolithInteropBenchmark.Report) {
        val passed=report.state==EidolithInteropQualification.State.PASS &&
            report.marker=="EIDOLITH_ANDROID_TERRAIN_BENCHMARK_COMPLETE" && report.sampleCount>=6 &&
            report.fenceP50Nanos!=null && report.fenceP95Nanos!=null && report.fenceP99Nanos!=null
        val json=JSONObject()
        json.put("status",if(passed) "measured" else report.state.name.lowercase(Locale.ROOT))
        json.put("sample_count",report.sampleCount)
        json.put("warmup_count",report.warmupCount)
        json.put("timeouts",report.timeouts)
        json.put("setup_ns",report.setupNanos)
        report.context?.take(256)?.let { json.put("selected_vulkan_context",it) }
        json.put("timing_scope","submit-return to observed Vulkan fence; includes driver/poll scheduling; not GPU timestamps or FPS")
        if(passed) {
            json.put("fence_p50_ns",report.fenceP50Nanos)
            json.put("fence_p95_ns",report.fenceP95Nanos)
            json.put("fence_p99_ns",report.fenceP99Nanos)
            json.put("job_p50_ns",report.jobP50Nanos)
            json.put("job_p95_ns",report.jobP95Nanos)
            json.put("job_p99_ns",report.jobP99Nanos)
        }
        nativeBenchmark=json
        benchmark.text=if(passed) "GPU benchmark\n${report.sampleCount} samples; fence p50 " +
            milliseconds(checkNotNull(report.fenceP50Nanos)) + " · p95 " + milliseconds(checkNotNull(report.fenceP95Nanos)) +
            "\nMeasured from submit-return to observed Vulkan fence, not GPU timestamps or FPS."
            else "GPU benchmark\nUnmeasured: " + when(report.state) {
                EidolithInteropQualification.State.UNSUPPORTED -> "native workload not supported."
                EidolithInteropQualification.State.CANCELLED -> "run interrupted."
                else -> "the workload did not qualify."
            }
    }

    private fun milliseconds(nanos:Long)=String.format(Locale.ROOT,"%.2f ms",nanos/1_000_000.0)

    private fun makeReport(interrupted:Boolean=false):JSONObject {
        val reason=if(interrupted) "The preview stopped before all checks completed. Nothing resumed automatically." else stopReason
        val report=EidolithDiagnosticExport.report(this,buildInteropJson(interrupted),softwareTelemetry,listOfNotNull(
            "Isolated renderer diagnostic, not a game or panel FPS benchmark.",
            "No network, account, or game-save access.",reason))
        return report.apply {
            put("run_outcome",if(reason==null) "completed" else "interrupted")
            if(reason!=null) put("interruption",reason)
        }
    }

    private fun buildInteropJson(interrupted:Boolean=false):JSONObject=JSONObject().apply {
        for(check in EidolithInteropCheck.entries) {
            val prior=readings[check.ordinal]
            val value=if(interrupted && prior.state in setOf(EidolithInteropState.WAITING,EidolithInteropState.RUNNING))
                Reading(EidolithInteropState.CANCELLED,EidolithInteropExplanation.INTERRUPTED) else prior
            put(check.name.lowercase(Locale.ROOT),JSONObject().apply {
                put("status",value.state.name.lowercase(Locale.ROOT))
                put("explanation",value.reason.text)
                if(value.count!=null) {
                    put("count",value.count)
                    put("unit",if(check==EidolithInteropCheck.NATIVE_BUFFER) "exact imported pixels" else "canonical premultiplied RGBA bytes")
                }
            })
        }
        put("gpu_benchmark",nativeBenchmark ?: JSONObject().put("status","unmeasured"))
    }

    private fun displayTelemetry(data:JSONObject) {
        val total=data.optJSONObject("window_total_ms")
        val samples=total?.optInt("samples") ?: 0
        val deadlineCount=data.optInt("window_deadline_observations")
        val dropped=data.optLong("window_reports_dropped_by_callback")
        val load=data.optJSONArray("memory_thermal_samples")
        var pss=0L
        var lastHeap=0L
        var thermal=-1
        var thermalLabel="unavailable"
        if(load!=null) for(i in 0 until load.length()) {
            val sample=load.optJSONObject(i) ?: continue
            pss=maxOf(pss,sample.optLong("process_pss_kib"))
            lastHeap=sample.optLong("process_native_heap_allocated_bytes",lastHeap)
            val status=sample.optInt("os_thermal_status",-1)
            if(status>thermal) {
                thermal=status
                thermalLabel=sample.optString("os_thermal_label","unknown")
            }
        }
        fun units(n:Double)=String.format(Locale.ROOT,"%.2f",n)
        sectionViews[0].text="Software frame pacing\n"+if(samples<=0) "Unmeasured, or Android reported no frame data."
            else "$samples synthetic-window samples; p50 ${units(checkNotNull(total).optDouble("p50"))} ms · " +
                 "p95 ${units(total.optDouble("p95"))} ms. Not game FPS or panel timing."
        sectionViews[1].text="Memory\n"+if(pss<=0) "OS process PSS unmeasured."
            else "Peak sampled process PSS ${units(pss/1024.0)} MiB; " +
                 "last native heap ${units(lastHeap/1_048_576.0)} MiB (not GPU memory)."
        sectionViews[2].text="Thermal\n"+if(thermal<0) "OS thermal severity unmeasured."
            else "Highest OS-reported severity: $thermalLabel. No temperature reading."
        sectionViews[3].text="Stability\n"+if(stopReason!=null) "Interrupted; no stability result."
            else if(samples<=0) "Unmeasured; no Android frame observations."
            else if(deadlineCount==0) "$dropped undelivered callbacks; deadline data unavailable. Not a soak test."
            else "${data.optInt("window_deadline_misses")} of $deadlineCount window deadlines missed; " +
                 "$dropped undelivered callbacks. Not a soak test."
    }

    private fun chooseReportDestination() {
        if(running || exportInFlight || latestReport==null) return
        try {
            startActivityForResult(EidolithDiagnosticExport.intent(),EXPORT_REQUEST)
        } catch(_:android.content.ActivityNotFoundException) {
            export.text="Document picker unavailable"
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=EXPORT_REQUEST || resultCode!=Activity.RESULT_OK || exportInFlight) return
        val uri=data?.data ?: return
        val report=latestReport ?: return
        exportInFlight=true
        export.isEnabled=false
        export.text="Exporting…"
        val app=applicationContext
        val worker=exportWorker ?: Executors.newSingleThreadExecutor { task ->
            Thread(task,"eidolith-diagnostic-export").apply { isDaemon=true }
        }.also { exportWorker=it }
        worker.execute {
            val written=runCatching { EidolithDiagnosticExport.write(app,uri,report); true }.getOrDefault(false)
            ui.post {
                if(isDestroyed) return@post
                exportInFlight=false
                export.text=if(written) "Report exported" else "Export failed; try again"
                export.isEnabled=!running
            }
        }
    }

    private fun summary():String = when {
        stopReason!=null -> checkNotNull(stopReason)
        readings.all { it.state==EidolithInteropState.PASSED } -> "Both interop checks passed. See the separate measurements below."
        readings.any { it.state==EidolithInteropState.CANCELLED } -> "Checks stopped. Run again when you're ready."
        readings.any { it.state==EidolithInteropState.FAILED } -> "One or more checks did not pass."
        readings.any { it.state==EidolithInteropState.NOT_SUPPORTED } -> "This device did not support all checks."
        else -> "Check results below. Not every check completed."
    }

    private fun refresh(check:EidolithInteropCheck) {
        rows[check.ordinal].text=format(check)
    }

    private fun format(check:EidolithInteropCheck):String {
        val value=readings[check.ordinal]
        return buildString {
            append(check.title).append(" — ").append(value.state.title)
            if(value.reason!=EidolithInteropExplanation.NONE) append("\n").append(value.reason.text)
            if(value.count!=null) {
                append("\nCompared: ").append(value.count)
                append(if(check==EidolithInteropCheck.NATIVE_BUFFER) " imported pixels." else " terrain bytes.")
            }
        }
    }

    private fun copyReadout() {
        if(running) return
        val report=latestReport?.toString(2) ?: return
        val clipboard=getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("EIDOLITH renderer checks",report))
        copy.text="Results copied"
    }

    override fun onSaveInstanceState(outState:Bundle) {
        super.onSaveInstanceState(outState)
        if(!::progress.isInitialized) return
        val report=if(running) makeReport(interrupted=true) else latestReport ?: return
        // This is derived diagnostics only, not game/player or native resource state.
        val json=report.toString()
        if(json.length<=65_536) {
            outState.putString("interop.readout",json)
            outState.putString("interop.benchmark.text",benchmark.text.toString().take(600))
        }
    }

    private fun restoreReadout(state:Bundle?) {
        val blob=state?.getString("interop.readout")?.takeIf { it.length<=65_536 } ?: return
        val report=runCatching { JSONObject(blob) }.getOrNull() ?: return
        if(report.optString("app_package")!=EIDOLITH_INTEROP_PACKAGE ||
            report.optString("schema")!="vesperwake-eidolith-diagnostic-v1") return
        val tested=report.optJSONObject("gpu_interop") ?: return
        for(check in EidolithInteropCheck.entries) {
            val value=tested.optJSONObject(check.name.lowercase(Locale.ROOT)) ?: continue
            val status=EidolithInteropState.entries.firstOrNull {
                it.name.equals(value.optString("status"),ignoreCase=true)
            } ?: EidolithInteropState.SKIPPED
            val reason=EidolithInteropExplanation.entries.firstOrNull {
                it.text==value.optString("explanation")
            } ?: EidolithInteropExplanation.NONE
            readings[check.ordinal]=Reading(status,reason,
                value.optInt("count",-1).takeIf { it in 0..1_000_000 })
            refresh(check)
        }
        if(report.optString("run_outcome")=="interrupted")
            stopReason=report.optString("interruption","Previous run interrupted. Nothing restarted automatically.").take(240)
        softwareTelemetry=report.optJSONObject("frame_memory_thermal") ?: JSONObject()
        nativeBenchmark=tested.optJSONObject("gpu_benchmark")
        displayTelemetry(softwareTelemetry)
        benchmark.text=state.getString("interop.benchmark.text")?.take(600)
            ?.takeUnless { stopReason!=null && it.contains("Running bounded") }
            ?: "GPU benchmark\nUnmeasured."
        latestReport=report
        progress.text=summary()
        run.text="Run checks again"
        copy.isEnabled=true
        export.isEnabled=true
    }

    override fun onStop() {
        if(running && finishingTelemetry==null) abortChecks("Checks interrupted when the preview went into the background.")
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig:Configuration) {
        super.onConfigurationChanged(newConfig)
        if(running && finishingTelemetry==null) abortChecks("Display changed. Run again for a single-layout measurement.")
    }

    override fun onDestroy() {
        ++generation
        nativeWatchdog?.let(ui::removeCallbacks)
        softwareFinish?.let(ui::removeCallbacks)
        reportWatchdog?.let(ui::removeCallbacks)
        driver?.let(::stopDriver)
        driver=null
        telemetry?.close()
        telemetry=null
        finishingTelemetry?.close()
        finishingTelemetry=null
        exportWorker?.shutdown()
        super.onDestroy()
    }

    private fun stopDriver(backend:EidolithInteropScreenDriver) {
        try { backend.close() }
        catch(_:LinkageError) {}
        catch(_:RuntimeException) {}
    }

    private fun text(label:String,sp:Float,color:Int,padTop:Int=0)=TextView(this).apply {
        text=label
        textSize=sp
        setTextColor(color)
        setPadding(0,dp(padTop),0,0)
        setTextIsSelectable(false)
    }

    private fun rowParams(top:Int)=LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(top) }
    private fun dp(n:Int):Int=(n*resources.displayMetrics.density+.5f).toInt()
}
