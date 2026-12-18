// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.View
import android.view.Window
import com.shamelessabyss.vesperwake.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

/** Own-app Window metrics only. No panel, root, profiler, log or device-file access. */
internal class EidolithDiagnosticTelemetry(
    private val activity:Activity,
    private val onThermalStop:()->Unit,
):AutoCloseable {
    private val main=Handler(Looper.getMainLooper())
    private val worker=HandlerThread("Eidolith local metrics").apply { start() }
    private val handler=Handler(worker.looper)
    private val power=activity.getSystemService(PowerManager::class.java)
    private val mem=activity.getSystemService(ActivityManager::class.java)
    private val reportSamples=JSONArray()
    private val total=LongArray(8192)
    private val gpu=LongArray(total.size)
    private var n=0
    private var gpuN=0
    private var seenDeadlines=0
    private var late=0
    private var droppedCallbacks=0L
    private var overflow=0L
    private var hotNotified=false
    private var attached=false
    private var started=0L
    private var paceStart=0L
    private var displayStart=JSONObject()
    @Volatile private var active=false
    @Volatile private var pacing=false
    @Volatile private var closed=false

    private val metrics=Window.OnFrameMetricsAvailableListener { _, frame, dropped ->
        if(active && pacing) {
            droppedCallbacks+=dropped.toLong()
            if(frame.getMetric(FrameMetrics.FIRST_DRAW_FRAME)!=1L) {
                val wall=frame.getMetric(FrameMetrics.TOTAL_DURATION)
                if(wall>=0) {
                    if(n<total.size) total[n++]=wall else overflow++
                    if(Build.VERSION.SDK_INT>=31) {
                        val deadline=frame.getMetric(FrameMetrics.DEADLINE)
                        if(deadline>0) { ++seenDeadlines; if(wall>=deadline) ++late }
                        val deviceGpu=frame.getMetric(FrameMetrics.GPU_DURATION)
                        if(deviceGpu>0 && gpuN<gpu.size) gpu[gpuN++]=deviceGpu
                    }
                }
            }
        }
    }

    private val health=object:Runnable {
        override fun run() {
            if(!active) return
            val thermal=sampleHealth()
            if(thermal!=null && thermal>=PowerManager.THERMAL_STATUS_SEVERE && !hotNotified) {
                hotNotified=true
                main.post { if(active && !closed) onThermalStop() }
            }
            if(active) handler.postDelayed(this,1_000L)
        }
    }

    fun start() {
        onMain()
        check(!closed && started==0L)
        started=SystemClock.elapsedRealtime()
        active=true
        displayStart=displayInfo()
        if(activity.window.decorView.isHardwareAccelerated) {
            attached=runCatching {
                activity.window.addOnFrameMetricsAvailableListener(metrics,handler)
            }.isSuccess
        }
        handler.post(health)
    }

    /** Call just before starting the bounded on-screen synthetic window workload. */
    fun beginPacing() {
        onMain()
        check(active && !pacing && paceStart==0L)
        paceStart=SystemClock.elapsedRealtime()
        pacing=true
    }

    fun stop(onDone:(JSONObject)->Unit) {
        onMain()
        if(!active || closed) return
        val end=SystemClock.elapsedRealtime()
        val displayEnd=displayInfo()
        active=false; pacing=false
        detach()
        handler.removeCallbacks(health)
        // Listener reports already queued can drain without touching final counters.
        handler.post {
            sampleHealth()
            val result=JSONObject().apply {
                put("window_scope","HWUI synthetic diagnostic view; not game FPS or panel presentation")
                put("window_listener_available",attached)
                put("session_elapsed_ms",(end-started).coerceAtLeast(0))
                put("pacing_elapsed_ms",if(paceStart>0) (end-paceStart).coerceAtLeast(0) else JSONObject.NULL)
                put("display_before",displayStart)
                put("display_after",displayEnd)
                put("window_total_ms",aggregate(total,n))
                put("window_gpu_ms",aggregate(gpu,gpuN))
                put("window_deadline_observations",seenDeadlines)
                put("window_deadline_misses",if(seenDeadlines>0) late else JSONObject.NULL)
                put("window_reports_dropped_by_callback",droppedCallbacks)
                put("window_sample_cap_overflow",overflow)
                put("thermal_abort_requested",hotNotified)
                put("memory_thermal_samples",reportSamples)
                put("limitations",JSONArray(listOf("No panel-present timestamps","No separate device-wide GPU memory or GPU temperature","Android thermal status is an OS severity indication, not degrees")))
            }
            worker.quitSafely()
            main.post { if(!closed) { closed=true; onDone(result) } }
        }
    }

    private fun sampleHealth():Int? {
        val thermal=if(Build.VERSION.SDK_INT>=29)
            runCatching { power?.currentThermalStatus }.getOrNull() else null
        if(reportSamples.length()<33) {
            val osMem=runCatching { ActivityManager.MemoryInfo().also { mem?.getMemoryInfo(it) } }.getOrNull()
            val proc=runCatching { Debug.MemoryInfo().also(Debug::getMemoryInfo).totalPss }.getOrNull()
            reportSamples.put(JSONObject().apply {
                put("offset_ms",(SystemClock.elapsedRealtime()-started).coerceAtLeast(0))
                put("process_pss_kib",proc?.takeIf { it>0 } ?: JSONObject.NULL)
                put("process_native_heap_allocated_bytes",Debug.getNativeHeapAllocatedSize())
                put("os_memory_available_bytes",osMem?.availMem?.takeIf { it>0 } ?: JSONObject.NULL)
                put("os_low_memory",if(mem!=null && osMem!=null) osMem.lowMemory else JSONObject.NULL)
                put("os_thermal_status",thermal ?: JSONObject.NULL)
                put("os_thermal_label",thermal?.let(::thermalLabel) ?: "unavailable")
            })
        }
        return thermal
    }

    private fun thermalLabel(n:Int):String=when(n) {
        0->"none"; 1->"light"; 2->"moderate"; 3->"severe"; 4->"critical"; 5->"emergency"; 6->"shutdown"; else->"unknown"
    }

    @Suppress("DEPRECATION")
    private fun displayInfo():JSONObject=JSONObject().apply {
        val d=if(Build.VERSION.SDK_INT>=30) activity.display else activity.windowManager.defaultDisplay
        val refresh=d?.refreshRate
        put("effective_refresh_hz",refresh?.takeIf { it.isFinite() && it>0f }?.toDouble() ?: JSONObject.NULL)
        put("window_width_px",activity.window.decorView.width)
        put("window_height_px",activity.window.decorView.height)
        put("rotation",d?.rotation ?: JSONObject.NULL)
    }

    private fun detach() {
        if(attached) runCatching { activity.window.removeOnFrameMetricsAvailableListener(metrics) }
    }
    override fun close() {
        onMain()
        if(closed) return
        closed=true; active=false; pacing=false
        detach()
        handler.removeCallbacks(health)
        worker.quitSafely()
    }
    private fun onMain() { check(Looper.myLooper()===Looper.getMainLooper()) }
    private fun aggregate(values:LongArray,count:Int):JSONObject=JSONObject().apply {
        put("samples",count)
        if(count==0) put("status","unmeasured")
        else {
            val v=values.copyOf(count).apply { sort() }
            fun q(p:Int)=v[((count*p+99)/100-1).coerceIn(v.indices)]/1_000_000.0
            put("p50",q(50));put("p95",q(95));put("p99",q(99));put("max",v.last()/1_000_000.0)
        }
    }
}

/** Repeatable small HWUI workload, not a reproduction of gameplay rendering. */
internal class EidolithPacingPanel(context:Context):View(context) {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private var frame=0
    var running=false
        set(active) { field=active; invalidate() }
    override fun onDraw(c:Canvas) {
        super.onDraw(c)
        c.drawColor(0xff121321.toInt())
        if(width<=0 || height<=0) return
        val dot=(minOf(width,height)*.042f).coerceAtLeast(1f)
        val w=width.toFloat(); val h=height.toFloat()
        for(i in 0 until 64) {
            val x=(i*73+frame*(i%3+1))%257*w/257f
            val y=(i*59+frame)%131*h/131f
            ink.color=if(i%3==0) 0xffa987ff.toInt() else if(i%3==1) 0xff576de5.toInt() else 0xff3d324f.toInt()
            c.drawCircle(x,y,dot*(1f+(i%4)*.25f),ink)
        }
        if(running && hasWindowFocus() && isShown) {
            frame=(frame+1)%4096
            postInvalidateOnAnimation()
        }
    }
}

internal object EidolithDiagnosticExport {
    fun intent():Intent=Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE); type="application/json"
        putExtra(Intent.EXTRA_TITLE,"EIDOLITH-diagnostics.json")
    }
    /** User-selected content destination only. Call on a worker thread. */
    fun write(context:Context,uri:Uri,report:JSONObject) {
        check(Looper.myLooper()!==Looper.getMainLooper() && uri.scheme=="content")
        val data=report.toString(2).encodeToByteArray()
        check(data.size in 1..524_288)
        checkNotNull(context.contentResolver.openOutputStream(uri,"w")).use { it.write(data) }
    }
    fun report(context:Context,gpuInterop:JSONObject,softwareFrameTelemetry:JSONObject,notes:List<String>):JSONObject {
        check(context.packageName=="com.shamelessabyss.vesperwake.preview.interop")
        return JSONObject().apply {
            put("schema","vesperwake-eidolith-diagnostic-v1")
            put("app_package",context.packageName)
            put("app_version",BuildConfig.VERSION_NAME)
            put("build_revision",BuildConfig.EIDOLITH_BUILD_REVISION)
            put("model",Build.MODEL)
            put("android_sdk",Build.VERSION.SDK_INT)
            put("abi",JSONArray(Build.SUPPORTED_ABIS.toList()))
            put("gpu_interop",gpuInterop)
            put("frame_memory_thermal",softwareFrameTelemetry)
            put("notes",JSONArray(notes.take(16).map { it.take(300) }))
            put("report_transport","local; shared only by owner")
        }
    }
}
