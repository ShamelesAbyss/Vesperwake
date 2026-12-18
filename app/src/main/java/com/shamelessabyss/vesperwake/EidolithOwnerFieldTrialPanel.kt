// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.widget.Button
import android.widget.TextView
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

internal interface EidolithOwnerNativeFactory {
    fun ownerFieldEndpoint(): EidolithFieldChunkWorkerEndpoint?
}

/** Solely constructed after the one-shot owner authority resolves to a fresh seed-8 directory. */
internal class EidolithOwnerFieldTrialPanel(private val owner: Activity,
                                            private val fieldWindow: android.view.View,
                                            private val namespace: FieldSaveNamespace,
                                            private val canRecord: () -> Boolean) : AutoCloseable {
    init { check(namespace.ownerTrial && EidolithOwnerFieldStorage.permitted(
        BuildConfig.DEBUG,BuildConfig.EIDOLITH_FIELD_TERRAIN,owner.packageName)) }
    companion object { private const val CAP_MS=60_000L }
    private val work=Executors.newSingleThreadExecutor { task -> Thread(task,"eidolith-owner-export").apply { isDaemon=true } }
    private val main=Handler(owner.mainLooper)
    private var record:EidolithOwnerFieldReport?=null
    private var observe:EidolithOwnerFieldWindowMetrics?=null
    private var sampler:HandlerThread?=null
    private var token:Any?=null
    private var reportJson:String?=null
    private var displayStart:EidolithOwnerFieldReport.Display?=null
    private var startMs=0L
    private var disposed=false
    private var finalizing=false
    val recording:Boolean get()=record!=null
    private val timeout=Runnable { finish(EidolithOwnerFieldReport.Stop.COMPLETED) }
    val button=Button(owner).apply {
        tag="EIDOLITH_FIELD_NOADB_LOCAL_PANEL_V1"
        text="Record Field"
        isAllCaps=false
        setOnClickListener {
            when {
                record!=null -> finish(EidolithOwnerFieldReport.Stop.INTERRUPTED)
                reportJson!=null -> presentExport()
                token==null -> begin()
            }
        }
    }
    private val posture=android.view.View.OnLayoutChangeListener { _, l,t,r,b, oldL,oldT,oldR,oldB ->
        if(record!=null && (r-l!=oldR-oldL || b-t!=oldB-oldT)) {
            finish(EidolithOwnerFieldReport.Stop.INTERRUPTED)
        }
    }
    init { fieldWindow.addOnLayoutChangeListener(posture) }
    fun draw(visible:Int, exactVulkan:Int, canvas:Int) { record?.fieldDraw(visible,exactVulkan,canvas) }
    fun pause() {
        if (record!=null) finish(EidolithOwnerFieldReport.Stop.INTERRUPTED)
        else if (token!=null && !finalizing) { token=null; button.isEnabled=true; button.text="Record Field" }
    }
    private fun begin() {
        if(!canRecord()) return
        val key=Any()
        token=key
        button.isEnabled=false
        button.text="Checking preview"
        val app=owner.applicationContext
        work.execute {
            val report=runCatching {
                val info=app.applicationInfo
                require(info.splitSourceDirs.isNullOrEmpty())
                val sum=MessageDigest.getInstance("SHA-256")
                File(info.sourceDir).inputStream().buffered().use { stream ->
                    val bytes=ByteArray(64*1024)
                    var read=stream.read(bytes)
                    while(read>=0) {
                        if(Thread.currentThread().isInterrupted) error("Cancelled")
                        sum.update(bytes,0,read)
                        read=stream.read(bytes)
                    }
                }
                val hex=sum.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                EidolithOwnerFieldReport.create(BuildConfig.DEBUG,BuildConfig.EIDOLITH_FIELD_TERRAIN,app.packageName,
                    namespace.ownerTrial,true,BuildConfig.EIDOLITH_OWNER_REVISION,hex,BuildConfig.EIDOLITH_OWNER_ROUTE,
                    EidolithOwnerFieldReport.Backend.VULKAN,EidolithOwnerFieldReport.Geometry.UNCLASSIFIED)
            }.getOrNull()
            main.post {
                if(disposed || token!==key) return@post
                token=null
                if(!canRecord()) {
                    button.isEnabled=true
                    button.text="Record Field"
                    return@post
                }
                if(report==null) {
                    button.isEnabled=true
                    button.text="Record Field"
                    AlertDialog.Builder(owner).setMessage("This APK could not be pinned for a Field recording.")
                        .setPositiveButton("Close",null).show()
                    return@post
                }
                sampler=HandlerThread("eidolith-owner-framemetrics").also { it.start() }
                observe=EidolithOwnerFieldWindowMetrics(owner.window,Handler(sampler!!.looper),report)
                displayStart=display()
                startMs=SystemClock.elapsedRealtime()
                record=report
                button.isEnabled=true
                button.text="Stop recording"
                main.postDelayed(timeout,CAP_MS)
            }
        }
    }
    private fun finish(outcome:EidolithOwnerFieldReport.Stop) {
        val current=record ?: return
        finalizing=true
        record=null
        val key=Any()
        token=key
        main.removeCallbacks(timeout)
        val handler=sampler
        val available=observe?.available == true
        observe?.close()
        observe=null
        sampler=null
        val end=display()
        val start=displayStart
        val elapsed=(SystemClock.elapsedRealtime()-startMs).coerceIn(0,120_000).toInt()
        button.isEnabled=false
        // Drain already queued FrameMetrics before finishing; no listener runs afterward.
        handler?.let {
            Handler(it.looper).post {
                val result=current.finish(outcome,available,0,elapsed,start,end)
                main.post finishOnMain@{
                    if(disposed || token!==key) return@finishOnMain
                    finalizing=false
                    token=null
                    reportJson=result
                    button.isEnabled=true
                    button.text="View Field report"
                    // Never force a modal open over gameplay or a backgrounded Activity.
                }
                it.quitSafely()
            }
        }
    }
    @Suppress("DEPRECATION")
    private fun display():EidolithOwnerFieldReport.Display? {
        val display=fieldWindow.display ?: return null
        if(fieldWindow.width !in 1..16384 || fieldWindow.height !in 1..16384) return null
        val hz=display.refreshRate.takeIf { it.isFinite() && it in 1f..480f }?.toInt()
        return EidolithOwnerFieldReport.Display(fieldWindow.width,fieldWindow.height,display.rotation,hz)
    }
    private fun presentExport() {
        val json=reportJson ?: return
        val body=TextView(owner).apply {
            text=json
            setTextIsSelectable(true)
        }
        AlertDialog.Builder(owner).setTitle("Local Field evidence")
            .setView(android.widget.ScrollView(owner).apply { addView(body) })
            .setNegativeButton("Close",null)
            .setNeutralButton("New recording") { _,_ -> reportJson=null; button.text="Record Field" }
            .setPositiveButton("Export…") { _,_ ->
                // No automatic destination; owner explicitly chooses where the JSON goes.
                owner.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(Intent.EXTRA_TEXT,json),"Export Field report"))
            }.show()
    }
    override fun close() {
        disposed=true
        fieldWindow.removeOnLayoutChangeListener(posture)
        token=null
        record=null
        main.removeCallbacks(timeout)
        observe?.close()
        observe=null
        sampler?.quitSafely()
        sampler=null
        work.shutdownNow()
    }
}
