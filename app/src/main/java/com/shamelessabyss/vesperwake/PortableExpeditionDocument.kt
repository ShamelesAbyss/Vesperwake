package com.shamelessabyss.vesperwake

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import com.shamelessabyss.vesperwake.core.ContinentalArchive
import com.shamelessabyss.vesperwake.core.PortableWorldSave
import com.shamelessabyss.vesperwake.core.PortableWorldSaveInput
import com.shamelessabyss.vesperwake.core.PortableWorldSaveOutput
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit new document only; no storage permissions or persistent URI grants. */
internal object PortableExpeditionDocument {
    private val ioBusy=AtomicBoolean(false)
    private val cancelBusy=AtomicBoolean(false)

    /** One process-wide transfer, even if a stuck provider outlives an Activity recreation. */
    class Stop {
        internal val remote=CancellationSignal()
        private val requested=AtomicBoolean(false)
        internal fun stopped():Boolean=requested.get()
        internal fun checkpoint() {
            if(stopped() || Thread.currentThread().isInterrupted) throw CancellationException()
        }
        fun cancel() {
            if(!requested.compareAndSet(false,true) || !cancelBusy.compareAndSet(false,true)) return
            try {
                daemon("vesper-cancel-document") {
                    try { runCatching { remote.cancel() } } finally { cancelBusy.set(false) }
                }
            } catch(_:RuntimeException) {
                cancelBusy.set(false) // local stop was already observed even if remote cancel cannot start
            }
        }
    }

    private fun daemon(name:String,action:()->Unit) {
        Thread(action,name).apply { isDaemon=true }.start()
    }

    fun busy():Boolean=ioBusy.get()

    fun begin(action:()->Unit):Boolean {
        if(!ioBusy.compareAndSet(false,true)) return false
        try {
            daemon("vesper-save-document") {
                try { action() } finally { ioBusy.set(false) }
            }
        } catch(_:RuntimeException) {
            ioBusy.set(false)
            return false
        }
        return true
    }

    fun createIntent(suggestedName:String,archive:Boolean=false)=Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type=if(archive)"application/zip" else "application/octet-stream"
        putExtra(Intent.EXTRA_TITLE,suggestedName)
        putExtra(Intent.EXTRA_LOCAL_ONLY,true)
    }

    fun openIntent()=Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        // Different local providers may classify .vwse differently; verify content, not MIME or extension.
        type="*/*"
        putExtra(Intent.EXTRA_LOCAL_ONLY,true)
        putExtra(Intent.EXTRA_ALLOW_MULTIPLE,false)
    }

    fun readVerified(resolver:ContentResolver,uri:Uri,stop:Stop):PortableWorldSave.Verified {
        require(accepts(uri))
        stop.checkpoint()
        val descriptor=resolver.openFileDescriptor(uri,"r",stop.remote)
            ?: throw IOException("Could not open the selected copy")
        val verified=ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { source ->
            require(descriptor.statSize<=PortableWorldSave.MAX_ENVELOPE_BYTES) { "Portable world document is too large" }
            PortableWorldSaveInput.read(source,stop::stopped)
        }
        stop.checkpoint()
        return verified
    }

    fun accepts(uri:Uri?):Boolean=uri?.scheme==ContentResolver.SCHEME_CONTENT &&
        uri.isHierarchical && !uri.authority.isNullOrBlank() && uri.pathSegments.isNotEmpty()

    fun selectedUri(data:Intent?):Uri? {
        val uri=data?.data?.takeIf(::accepts) ?: return null
        val extras=data.clipData ?: return uri
        if(extras.itemCount!=1) return null
        val item=extras.getItemAt(0)
        return uri.takeIf { item.uri==uri && item.intent==null && item.text==null && item.htmlText==null }
    }

    enum class Outcome { VERIFIED, NONEMPTY_DESTINATION, UNKNOWN_DESTINATION_LENGTH, READBACK_MISMATCH }

    /** Caller must supply the one URI from its own create-document result. */
    fun writeAndVerify(resolver:ContentResolver,uri:Uri,bytes:ByteArray,stop:Stop,archive:Boolean=false):Outcome {
        val limit=if(archive)ContinentalArchive.MAX_BYTES else PortableWorldSave.MAX_ENVELOPE_BYTES
        require(accepts(uri) && bytes.size in 1..limit)
        stop.checkpoint()
        // Some system pickers let users select Replace. Never open the URI in truncate mode.
        val output=resolver.openFileDescriptor(uri,"rw",stop.remote)
            ?: throw IOException("Could not open the selected document")
        val size=output.statSize
        ParcelFileDescriptor.AutoCloseOutputStream(output).use { stream ->
            val result=if(archive)PortableWorldSaveOutput.writeArchive(stream.channel,size,bytes,stop::stopped)
                else PortableWorldSaveOutput.writeEmpty(stream.channel,size,bytes,stop::stopped)
            when(result) {
                PortableWorldSaveOutput.Result.NONEMPTY -> return Outcome.NONEMPTY_DESTINATION
                PortableWorldSaveOutput.Result.UNKNOWN_LENGTH -> return Outcome.UNKNOWN_DESTINATION_LENGTH
                PortableWorldSaveOutput.Result.WRITTEN -> Unit
            }
            stream.flush()
        }
        stop.checkpoint()
        val input=resolver.openFileDescriptor(uri,"r",stop.remote)
            ?: throw IOException("Could not reopen the selected document")
        val matches=ParcelFileDescriptor.AutoCloseInputStream(input).use { stream ->
            if(archive)ContinentalArchive.matches(stream,bytes,stop::stopped)
            else PortableWorldSave.encode(PortableWorldSaveInput.read(stream,stop::stopped).originalBytes()).contentEquals(bytes)
        }
        stop.checkpoint()
        return if(matches) Outcome.VERIFIED else Outcome.READBACK_MISMATCH
    }
}
