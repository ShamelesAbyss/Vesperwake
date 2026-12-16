package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Experimental local capability enumeration. This does not choose the actual backend. */
internal object VulkanProbe {
    private val busy=AtomicBoolean()
    private val worker=Executors.newSingleThreadExecutor { task ->
        Thread(task,"vesper-vulkan-probe").apply { isDaemon=true }
    }
    private val main=Handler(Looper.getMainLooper())
    fun request(deliver:(String)->Unit):Boolean {
        if(!busy.compareAndSet(false,true)) return false
        val sent=AtomicBoolean()
        fun publish(text:String) { if(sent.compareAndSet(false,true)) main.post { deliver(text) } }
        val timeout=Runnable { publish("No result within 4 seconds; the renderer is unchanged.") }
        main.postDelayed(timeout,4000)
        worker.execute {
            try { publish(inspect()) }
            finally { main.removeCallbacks(timeout); busy.set(false) }
        }
        return true
    }
    private fun inspect():String {
        if(Build.SUPPORTED_ABIS.none{ it=="arm64-v8a" || it=="x86_64" }) return "unavailable: ABI outside probe package"
        return try {
            System.loadLibrary("vesper_probe")
            nativeInspect()
        } catch(_:LinkageError) {
            "unavailable: optional native probe not loaded"
        } catch(_:SecurityException) {
            "unavailable: optional native probe load denied"
        }
    }
    private external fun nativeInspect():String
}
internal fun showVulkanInfo(activity:Activity) {
    val dialog=AlertDialog.Builder(activity).setTitle("Vulkan capability check")
        .setMessage("Checking this device locally. Gameplay still uses Canvas.")
        .setPositiveButton("Close",null).show()
    val owner=WeakReference(activity)
    val visible=WeakReference(dialog)
    val accepted=VulkanProbe.request { result ->
        val a=owner.get() ?: return@request
        val d=visible.get() ?: return@request
        if(!a.isDestroyed && !a.isFinishing && d.isShowing)
            d.setMessage("$result\n\nThis does not measure frame rate or enable Vulkan rendering.")
    }
    if(!accepted) dialog.setMessage("The previous driver query is still running. The renderer is unchanged.")
}
