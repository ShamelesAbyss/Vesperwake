// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation
import com.shamelessabyss.vesperwake.core.EidolithLiveSceneSource
import com.shamelessabyss.vesperwake.core.EidolithExpeditionFrame
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Backend
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.State
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Stop
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Ticket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Default-off strict GPU handoff. Does not launch a game or call Canvas.
 * UI owns the shared route gate; a dedicated injected Handler owns GPU calls.
 */
internal class EidolithStrictQaSurface(
    private val view:TextureView,private val ui:Handler,private val worker:Handler,
    private val gate:EidolithStrictPresentation,private val generation:Long,
    private val backend:NativeBackend,private val onState:(Long,State,Stop?,Fault?,Long?)->Unit,
    private val sampleTexture:((TextureView,Ticket)->Sample)?=null,
    private val requireExpedition:Boolean=false,
    private val onDrawable:()->Unit={},
    private val onDiscardUnobserved:(Ticket)->Unit={}
):TextureView.SurfaceTextureListener {
    internal enum class Sample { RETRY, NEW_IMAGE, PRIOR_IMAGE }
    internal enum class Fault { PREFLIGHT_UNAVAILABLE, SURFACE_UNAVAILABLE, OPEN_OR_QUEUE_REJECTED, WORKER_UNAVAILABLE, CONSUMER_NOT_MATCHED, ACK_REJECTED }
    internal interface NativeBackend {
        val route:Backend
        // Real independent capability gate; a terrain-only diagnostic must return false.
        val sliceAvailable:Boolean
        fun open(surface:Surface,generation:Long,width:Int,height:Int,initial:ByteArray,
                 expedition:EidolithExpeditionFrame?):Boolean
        fun queue(ticket:Ticket,packet:ByteArray,expedition:EidolithExpeditionFrame?):Boolean
        fun acknowledge(ticket:Ticket):Boolean
        fun discardUnobserved(ticket:Ticket):Boolean=false
        // True only if all producer and consumer debt retired, not vkDeviceWaitIdle alone.
        fun closeRetired(generation:Long):Boolean
    }
    private class Lease(val texture:SurfaceTexture,val width:Int,val height:Int,val backendHold:NativeBackend) {
        val current=AtomicBoolean(true)
        val destroyRequested=AtomicBoolean(false)
        var surface:Surface?=null // Worker only.
        var nativeAttempted=false // Worker only; an unresolved open may still own partial state.
        var opened=false
        var cleanupDone=false
        var cleanupAttempted=false
        var textureReleased=false
    }
    private var lease:Lease?=null // UI only.
    private var attached=false
    private data class Submission(val ticket:Ticket,val scene:ByteArray,val expedition:EidolithExpeditionFrame?)
    private var outstanding:Submission?=null
    private var ackPosted=false
    private var earlySample:Ticket?=null
    private var queuedTicket:Ticket?=null
    private fun checkUi()=check(Looper.myLooper()===ui.looper && worker.looper!==ui.looper)
    private var terminalStop:Stop?=null
    private var terminalFault:Fault?=null
    private fun state(observedSerial:Long?=null)=onState(generation,gate.state,terminalStop,terminalFault,observedSerial)
    private fun owned(l:Lease)=lease===l&&l.current.get()&&gate.generation==generation

    fun attach():Boolean {
        checkUi()
        if(attached||view.surfaceTextureListener!=null||!gate.open(generation,backend.route))return false
        attached=true
        view.isClickable=false
        view.alpha=0f
        if(!backend.sliceAvailable) {
            terminalStop=Stop.BACKEND_UNAVAILABLE;terminalFault=Fault.PREFLIGHT_UNAVAILABLE
            check(gate.retire(generation,Stop.BACKEND_UNAVAILABLE))
            check(gate.finishRetirement(generation,true)) // No native or Android object was acquired.
            state()
            return false
        }
        state()
        view.surfaceTextureListener=this
        val existing=view.surfaceTexture
        if(view.isAvailable&&existing!=null)onSurfaceTextureAvailable(existing,view.width,view.height)
        return true
    }
    override fun onSurfaceTextureAvailable(texture:SurfaceTexture,w:Int,h:Int) {
        checkUi()
        if(!attached||lease!=null||gate.generation!=generation||gate.state!=State.STARTING)return
        if(w<=0||h<=0||!exclusive.compareAndSet(false,true)) {
            terminalStop=Stop.CLOSED;terminalFault=Fault.SURFACE_UNAVAILABLE
            check(gate.retire(generation,Stop.CLOSED));check(gate.finishRetirement(generation,true));state();return
        }
        texture.setDefaultBufferSize(192,128)
        lease=Lease(texture,192,128,backend).also { retained=it }
        onDrawable()
    }
    fun acceptsOffer():Boolean {
        checkUi()
        return lease?.let(::owned)==true && outstanding==null &&
            (gate.state==State.STARTING||gate.state==State.OBSERVED)
    }
    fun offer(frame:EidolithLiveSceneSource.Offered):Ticket? {
        checkUi()
        val l=lease?.takeIf(::owned) ?: return null
        val pair=frame.expeditionFrame
        if(frame.key.surfaceGeneration!=generation||frame.key.width!=l.width||frame.key.height!=l.height||
            (requireExpedition && pair==null) || (pair!=null && pair.key!=frame.key))return null
        val scene=pair?.sceneBytes() ?: frame.packet.copyOf()
        if(scene.isEmpty()||scene.size>68*1024)return null
        val ticket=gate.offer() ?: return null
        val submission=Submission(ticket,scene,pair)
        outstanding=submission
        if(worker.post {
                if(!l.current.get())return@post
                val ok=try {
                    if(!l.opened) {
                        val surface=Surface(l.texture)
                        l.surface=surface
                        l.nativeAttempted=true
                        l.opened=backend.open(surface,generation,l.width,l.height,submission.scene,submission.expedition)
                    }
                    l.current.get()&&l.opened&&backend.queue(ticket,submission.scene,submission.expedition)
                } catch(_:RuntimeException){false} catch(_:LinkageError){false}
                ui.post reportQueue@{
                    if(!owned(l)||outstanding!==submission)return@reportQueue
                    if(ok&&gate.queued(ticket)) {
                        queuedTicket=ticket
                        view.alpha=1f // Provisional visibility; not proof or RUNNING.
                        state()
                        if(sampleTexture!=null) retryCapture(ticket,0)
                    } else retire(Stop.FAILED,Fault.OPEN_OR_QUEUE_REJECTED)
                }
            }) return ticket
        retire(Stop.FAILED,Fault.WORKER_UNAVAILABLE)
        return null
    }
    // Only the trusted consumer witness may call this. A TextureView update alone
    // has no exact serial and is deliberately insufficient.
    fun observeFromTrustedConsumer(ticket:Ticket):Boolean {
        checkUi()
        val l=lease?.takeIf(::owned) ?: return false
        if(outstanding?.ticket!=ticket||queuedTicket!=ticket||ackPosted||!(gate.state==State.QUEUED_UNOBSERVED||gate.state==State.OBSERVED))return false
        ackPosted=true
        if(worker.post {
                if(!l.current.get())return@post
                val ok=try { backend.acknowledge(ticket) }catch(_:RuntimeException){false}catch(_:LinkageError){false}
                ui.post reportAck@{
                    if(!owned(l)||outstanding?.ticket!=ticket)return@reportAck
                    ackPosted=false
                    if(ok&&gate.observed(ticket)) {
                        outstanding=null;queuedTicket=null
                        view.alpha=1f
                        state(ticket.serial)
                    } else retire(Stop.FAILED,Fault.ACK_REJECTED)
                }
            })return true
        retire(Stop.FAILED,Fault.WORKER_UNAVAILABLE);return false
    }
    fun retire(reason:Stop,fault:Fault?=null) {
        checkUi()
        val l=lease
        view.alpha=0f
        if(!gate.retire(generation,reason))return
        terminalStop=reason;terminalFault=fault
        l?.current?.set(false)
        outstanding=null;queuedTicket=null;ackPosted=false
        state()
        if(l==null){gate.finishRetirement(generation,true);state();return}
        if(!worker.post { cleanup(l) }) { gate.finishRetirement(generation,false);state() }
    }
    private fun cleanup(l:Lease) {
        if(!l.cleanupAttempted) {
            l.cleanupAttempted=true
            val safe=try {!l.nativeAttempted||backend.closeRetired(generation)}
                catch(_:RuntimeException){false}catch(_:LinkageError){false}
            if(safe) {
                l.surface?.release();l.surface=null
                l.cleanupDone=true
                if(retained===l) { retained=null;exclusive.set(false) }
            }
            ui.post { if(gate.finishRetirement(generation,safe))state() }
        }
        if(l.cleanupDone&&l.destroyRequested.get()&&!l.textureReleased) {
            l.texture.release();l.textureReleased=true
        }
    }
    override fun onSurfaceTextureSizeChanged(texture:SurfaceTexture,w:Int,h:Int) {
        checkUi()
        if(lease?.texture===texture)retire(Stop.RESIZE_OR_BACKGROUND)
    }
    override fun onSurfaceTextureDestroyed(texture:SurfaceTexture):Boolean {
        checkUi()
        val l=lease?.takeIf { it.texture===texture } ?: return true
        l.destroyRequested.set(true)
        retire(Stop.RESIZE_OR_BACKGROUND)
        worker.post { cleanup(l) }
        lease=null
        return false // Texture remains ours until worker proves no native use, or is quarantined.
    }
    private fun discardDuplicate(ticket:Ticket) {
        val l=lease?.takeIf(::owned) ?: return
        if(gate.state!=State.OBSERVED||outstanding?.ticket!=ticket||queuedTicket!=ticket||ackPosted)return
        ackPosted=true
        if(!worker.post {
            if(!l.current.get())return@post
            val ok=try { backend.discardUnobserved(ticket) } catch(_:RuntimeException){false} catch(_:LinkageError){false}
            ui.post finish@{
                if(!owned(l)||outstanding?.ticket!=ticket)return@finish
                ackPosted=false
                if(ok&&gate.discardUnobservedDuplicate(ticket)) {
                    outstanding=null;queuedTicket=null
                    onDiscardUnobserved(ticket)
                } else retire(Stop.FAILED,Fault.ACK_REJECTED)
            }
        })retire(Stop.FAILED,Fault.WORKER_UNAVAILABLE)
    }
    private fun retryCapture(ticket:Ticket,attempt:Int) {
        ui.postDelayed({
            if(queuedTicket!=ticket||ackPosted||lease?.current?.get()!=true)return@postDelayed
            val sample=try { sampleTexture?.invoke(view,ticket) }catch(_:RuntimeException){null}
            when(sample) {
                Sample.NEW_IMAGE -> observeFromTrustedConsumer(ticket)
                Sample.PRIOR_IMAGE -> discardDuplicate(ticket)
                else -> if(attempt<7)retryCapture(ticket,attempt+1) else retire(Stop.FAILED,Fault.CONSUMER_NOT_MATCHED)
            }
        },32L)
    }
    override fun onSurfaceTextureUpdated(texture:SurfaceTexture) {
        checkUi()
        val l=lease?.takeIf(::owned) ?: return
        val ticket=queuedTicket ?: return
        if(l.texture!==texture||outstanding?.ticket!=ticket||ackPosted||earlySample==ticket)return
        earlySample=ticket
        val sample=try { sampleTexture?.invoke(view,ticket) }catch(_:RuntimeException){null}
        // PRIOR can be the previous image before Android latches the new buffer.
        // Only an exact positive sample can advance; the existing timer owns duplicate/failure outcomes.
        if(sample==Sample.NEW_IMAGE)observeFromTrustedConsumer(ticket)
    }
    companion object {
        private val exclusive=AtomicBoolean(false)
        @Volatile private var retained:Lease?=null // Bounded if worker dies or native retirement is unproven.
    }
}
