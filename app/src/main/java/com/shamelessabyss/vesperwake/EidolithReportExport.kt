// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Owner-initiated Storage Access Framework export, never an automatic network operation. */
internal class EidolithReportExport(private val activity: Activity, private val status: (String) -> Unit) {
    private val ui = Handler(Looper.getMainLooper())
    private var pending: Pair<Int,ByteArray>? = null
    private var closed = false
    private fun allowed() = !closed && EidolithCandidateProvider.active(activity.packageName)
    @Suppress("DEPRECATION")
    fun select(report: ByteArray) {
        if (!allowed() || pending != null || writing.get() || report.isEmpty() || report.size > 16_384) return
        val code = requests.getAndUpdate { if (it < 7400) it+1 else it }
        if (code >= 7400) { status("Restart this diagnostic app before exporting again."); return }
        pending = code to report.copyOf()
        try {
            activity.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "eidolith-gameplay-report.json")
            }, code)
        } catch (_: RuntimeException) {
            pending = null
            status("Android could not open the document picker.")
        }
    }

    fun consume(code: Int, result: Int, data: Intent?): Boolean {
        if (code !in 5401..7399) return false
        val awaiting = pending ?: return true
        if (code != awaiting.first) return true
        pending = null
        if (!allowed()) return true
        if (result != Activity.RESULT_OK) { status("Diagnostic export canceled."); return true }
        val uri = data?.data
        if (uri?.scheme != "content" || uri.authority.isNullOrBlank() || !writing.compareAndSet(false,true)) {
            status("Android did not provide a writable diagnostic document.")
            return true
        }
        val resolver = activity.applicationContext.contentResolver
        try {
            Thread({
                val outcome = try {
                    val exact = awaiting.second
                    val wrote = resolver.openOutputStream(uri,"wt")?.use { it.write(exact); it.flush() } != null
                    if (!wrote) 0 else {
                        // Read at most the designated report size plus one, from the selected URI only.
                        val same = try {
                            resolver.openInputStream(uri)?.use { stream ->
                                var i=0
                                val data=ByteArray(exact.size)
                                while(i<data.size) {
                                    val n=stream.read(data,i,data.size-i)
                                    if(n<=0) break
                                    i+=n
                                }
                                i==data.size && stream.read()==-1 && data.contentEquals(exact)
                            } == true
                        } catch (_: Exception) { false }
                        if(same) 2 else 1
                    }
                } catch (_: Exception) { 0 } finally { writing.set(false) }
                ui.post { if (allowed()) status(when(outcome) {
                    2 -> "Diagnostic report written and verified."
                    1 -> "Report written, but Android did not verify the file."
                    else -> "Report could not be written; the selected document may be empty or partial."
                }) }
            },"eidolith-report-export").apply { isDaemon = true }.start()
        } catch (_: RuntimeException) {
            writing.set(false)
            status("Diagnostic export could not start.")
        }
        return true
    }

    fun close() { closed = true; pending = null }
    private companion object {
        private val requests = AtomicInteger(5401)
        private val writing = AtomicBoolean(false)
    }
}
