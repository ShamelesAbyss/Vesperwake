package com.shamelessabyss.vesperwake

import android.content.res.AssetManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log

/**
 * One bounded decode of two fixed bundled PNGs. All ownership lives on the main
 * thread, and the single temporary worker never retains an Activity, loads a
 * world, uses the simulation lane, or calls graphics drawing code.
 */
internal object SpriteAtlasWarmup {
    private val main = Handler(Looper.getMainLooper())
    private var pending: Work? = null

    private class Work {
        var retainForMenu = false
        var completed = false
        var atlas: SpriteAtlas? = null
        var take: ((SpriteAtlas) -> Unit)? = null
    }

    fun prewarm(assets: AssetManager) {
        checkMain()
        val work = pending ?: start(assets)
        if (work.take == null) work.retainForMenu = true
    }

    fun claim(assets: AssetManager, bind: (SpriteAtlas) -> Unit): AutoCloseable {
        checkMain()
        val work = pending ?: start(assets)
        // A second, overlapping temporary Field never shares mutable atlas draw
        // state with the first. Its normal vector path is safe until next entry.
        if (work.take != null) return AutoCloseable { }
        work.retainForMenu = false
        work.take = bind
        if (work.completed) main.post { settle(work) }
        return AutoCloseable {
            checkMain()
            if (pending === work && work.take === bind) {
                work.take = null
                settle(work)
            }
        }
    }

    fun discardUnclaimed() {
        checkMain()
        pending?.let { work ->
            work.retainForMenu = false
            settle(work)
        }
    }

    private fun start(assets: AssetManager): Work {
        val work = Work()
        pending = work
        Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            val begun = SystemClock.elapsedRealtime()
            val result = runCatching { SpriteAtlas(assets) }.getOrNull()
            val elapsedMs = SystemClock.elapsedRealtime() - begun
            main.post {
                work.completed = true
                work.atlas = result
                Log.i(TAG, "atlas decoded_bytes=${result?.decodedBytes ?: 0} elapsed_ms=$elapsedMs")
                settle(work)
            }
        }, "vesper-startup-atlas").apply { isDaemon = true; start() }
        return work
    }

    private fun settle(work: Work) {
        if (pending !== work || !work.completed) return
        val bind = work.take
        if (bind == null && work.retainForMenu) return
        pending = null
        work.take = null
        val atlas = work.atlas
        work.atlas = null
        if (atlas != null && bind != null) {
            // The Field exclusively owns and closes the instance from this point.
            Log.i(TAG, "atlas claimed_bytes=${atlas.decodedBytes}")
            bind(atlas)
        } else atlas?.close()
    }

    private fun checkMain() { check(Looper.myLooper() === Looper.getMainLooper()) }

    private const val TAG = "VesperAwakening"
}
