// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith
import android.content.res.AssetManager
import android.os.SystemClock
import com.shamelessabyss.vesperwake.BuildConfig
import android.view.Surface
import android.view.TextureView
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank
import com.shamelessabyss.vesperwake.ExpeditionAtlasAsset
import com.shamelessabyss.vesperwake.core.EidolithStrictPixelProof
import com.shamelessabyss.vesperwake.core.EidolithQaPixelDiff
import com.shamelessabyss.vesperwake.core.EidolithExpeditionFrame
import com.shamelessabyss.vesperwake.core.EidolithSceneTuple
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Backend
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Ticket
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object EidolithVulkanSceneSession {
    @JvmStatic external fun nativeOpen(surface:Surface,scene:ByteArray,art:ByteBuffer,g:Long,w:Long,v:Long,f:Long,e:Long):Int
    @JvmStatic external fun nativePresent(scene:ByteArray,proof:ByteArray,g:Long,w:Long,v:Long,f:Long,e:Long,serial:Long):Int
    @JvmStatic external fun nativeOpenExpedition(surface:Surface,scene:ByteArray,companion:ByteArray,atlas:ByteBuffer,
                                                    g:Long,w:Long,v:Long,f:Long,e:Long):Int
    @JvmStatic external fun nativePresentExpedition(scene:ByteArray,companion:ByteArray,proof:ByteArray,
                                                       g:Long,w:Long,v:Long,f:Long,e:Long,serial:Long):Int
    @JvmStatic external fun nativeAcknowledge(g:Long,serial:Long):Int
    @JvmStatic external fun nativeDiscardUnobserved(g:Long,serial:Long):Int
    @JvmStatic external fun nativeClose(g:Long):Int
    @JvmStatic external fun nativeTrace(g:Long,serial:Long,output:LongArray):Int
}

/** Exact candidate slice only; this does not certify full legacy scene parity or scanout. */
internal class EidolithStrictQaBackend(
    override val route:Backend,private val assets:AssetManager,
    override val sliceAvailable:Boolean,private val directNeverOpenedOrRetired:Boolean
):EidolithStrictQaSurface.NativeBackend {
    private class Evidence(val ticket:Ticket,val pixels:IntArray,val trace:LongArray?)
    @Volatile private var evidence:Evidence?=null
    private var lastObserved:IntArray?=null // UI only.
    private var lastObservedActual:IntArray?=null
    private var lastObservedLimit=0
    var lastConsumerAcceptedMax:Int?=null
        private set
    var lastConsumerPolicy="NOT_SAMPLED"
        private set
    var lastConsumerProbe="NOT_SAMPLED"
        private set
    var lastConsumerDiff:EidolithQaPixelDiff.Summary?=null
        private set
    private var bank:ByteArray?=null
    private var expeditionAtlas:ByteBuffer?=null
    private var expeditionOpen=false
    private var open=false
    private var submitted=false
    private var uncertain=false
    private var linked=false
    @Volatile var lastBackendFailure:String?=null
        private set
    @Volatile var lastVulkanTrace:LongArray?=null
        private set
    private fun recordVulkanTrace(generation:Long,serial:Long) {
        val out=LongArray(27)
        lastVulkanTrace=try {
            if(EidolithVulkanSceneSession.nativeTrace(generation,serial,out)==1 &&
                out[0]==1L && out[1]==generation && out[2]==serial)out else null
        } catch(_:LinkageError){null}
    }
    private fun backendReject(reason:String):Boolean { lastBackendFailure=reason;return false }
    private fun key(bytes:ByteArray):EidolithSceneTuple.Key? {
        if(bytes.size<68)return null
        val b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.position(8)
        return EidolithSceneTuple.Key(b.long,b.long,b.long,b.long,b.long,b.int,b.int)
            .takeIf { EidolithSceneTuple.matches(bytes,it) }
    }
    override fun open(surface:Surface,generation:Long,width:Int,height:Int,initial:ByteArray,
                      expedition:EidolithExpeditionFrame?):Boolean {
        lastBackendFailure=null
        val k=key(initial) ?: return backendReject("OPEN_PACKET_REJECTED_BEFORE_JNI")
        if(k.surfaceGeneration!=generation||k.width!=width||k.height!=height||!surface.isValid)
            return backendReject("OPEN_SURFACE_OR_SCOPE_REJECTED_BEFORE_JNI")
        if(expedition!=null) return openExpedition(surface,generation,k,initial,expedition)
        val bankBuffer=EidolithTerrainTileBank.prepare(assets).pixels()
        if(route==Backend.VULKAN) {
            linked=try { System.loadLibrary("vesper_wsi");true }catch(_:LinkageError){false}
            if(!linked)return backendReject("VULKAN_LIBRARY_UNAVAILABLE")
            open=EidolithVulkanSceneSession.nativeOpen(surface,initial,bankBuffer,generation,k.worldGeneration,
                k.viewportRevision,k.frameRevision,k.artEpoch)==1
            recordVulkanTrace(generation,0)
            if(!open) lastBackendFailure="VULKAN_OPEN_REJECTED"
        } else {
            val bytes=ByteArray(bankBuffer.remaining()).also { bankBuffer.get(it) }
            bank=bytes
            val result=EidolithAngleNative.open(surface,generation,k.artEpoch,width,height,bytes,directNeverOpenedOrRetired)
            uncertain=result==EidolithAngleNative.Open.QUARANTINED
            open=result==EidolithAngleNative.Open.OPENED_NO_PRESENT
            if(!open)lastBackendFailure=EidolithAngleNative.latestFailure?.name ?: "ANGLE_OPEN_REJECTED"
        }
        return open
    }
    override fun queue(ticket:Ticket,packet:ByteArray,expedition:EidolithExpeditionFrame?):Boolean {
        evidence=null
        lastBackendFailure=null
        val k=key(packet) ?: return backendReject("SUBMIT_PACKET_REJECTED_BEFORE_JNI")
        if(!open||k.surfaceGeneration!=ticket.generation||ticket.backend!=route)
            return backendReject("SUBMIT_SCOPE_REJECTED_BEFORE_JNI")
        if(expeditionOpen!=(expedition!=null))return backendReject("EXPEDITION_MODE_MISMATCH")
        if(expeditionOpen && expeditionAtlas?.remaining()!=ExpeditionAtlasAsset.STATIC_BYTES)
            return backendReject("EXPEDITION_ATLAS_NOT_PINNED")
        submitted=true
        val rgba=if(expedition!=null) {
            queueExpedition(ticket,k,packet,expedition) ?: return false
        } else if(route==Backend.VULKAN) {
            val pixels=ByteArray(k.width*k.height*4)
            val result=EidolithVulkanSceneSession.nativePresent(packet,pixels,ticket.generation,k.worldGeneration,
                    k.viewportRevision,k.frameRevision,k.artEpoch,ticket.serial)
            recordVulkanTrace(ticket.generation,ticket.serial)
            if(result!=1)return backendReject("VULKAN_SUBMISSION_REJECTED")
            rgbaArgb(pixels)
        } else {
            val expected=angleReference(packet,k,bank ?: return backendReject("ANGLE_BANK_MISSING_BEFORE_JNI"))
                ?: return backendReject("ANGLE_REFERENCE_REJECTED_BEFORE_JNI")
            if(EidolithAngleNative.submit(ticket.serial,ticket.generation,k.worldGeneration,k.viewportRevision,
                    k.frameRevision,k.artEpoch,packet)!=EidolithAngleNative.Submit.EGL_QUEUED_ONLY)
                return backendReject(EidolithAngleNative.latestFailure?.name ?: "ANGLE_SUBMISSION_REJECTED")
            expected
        }
        evidence=Evidence(ticket,rgba,if(route==Backend.VULKAN)lastVulkanTrace?.copyOf() else null)
        return true
    }
    private fun openExpedition(surface:Surface,generation:Long,key:EidolithSceneTuple.Key,scene:ByteArray,
                               frame:EidolithExpeditionFrame):Boolean {
        if(key!=frame.key)return backendReject("EXPEDITION_OPEN_SCOPE_MISMATCH")
        val atlas=try { ExpeditionAtlasAsset.load(assets) }
            catch(_:java.io.IOException) { return backendReject("EXPEDITION_ATLAS_UNAVAILABLE") }
            catch(_:IllegalArgumentException) { return backendReject("EXPEDITION_ATLAS_REJECTED") }
        expeditionAtlas=atlas
        open=if(route==Backend.VULKAN) {
            linked=try { System.loadLibrary("vesper_wsi");true } catch(_:LinkageError){false}
            if(!linked)return backendReject("VULKAN_LIBRARY_UNAVAILABLE")
            val result=try {
                EidolithVulkanSceneSession.nativeOpenExpedition(surface,scene,frame.visualBytes(),atlas,generation,
                    key.worldGeneration,key.viewportRevision,key.frameRevision,key.artEpoch)
            } catch(_:LinkageError) { return backendReject("EXPEDITION_VULKAN_PAIR_ABI_NOT_LINKED") }
              catch(_:RuntimeException) { uncertain=true; return backendReject("EXPEDITION_VULKAN_OPEN_EXCEPTION") }
            recordVulkanTrace(generation,0)
            if(result!=1) lastBackendFailure="EXPEDITION_VULKAN_OPEN_REJECTED"
            result==1
        } else {
            val result=try {
                EidolithAngleNative.openExpedition(surface,generation,key.artEpoch,key.width,key.height,atlas,
                    directNeverOpenedOrRetired)
            } catch(_:LinkageError) { return backendReject("EXPEDITION_ANGLE_PAIR_ABI_NOT_LINKED") }
              catch(_:RuntimeException) { uncertain=true; return backendReject("EXPEDITION_ANGLE_OPEN_EXCEPTION") }
            uncertain=result==EidolithAngleNative.Open.QUARANTINED
            if(result!=EidolithAngleNative.Open.OPENED_NO_PRESENT)
                lastBackendFailure=EidolithAngleNative.latestFailure?.name ?: "EXPEDITION_ANGLE_OPEN_REJECTED"
            result==EidolithAngleNative.Open.OPENED_NO_PRESENT
        }
        expeditionOpen=open
        return open
    }
    private fun queueExpedition(ticket:Ticket,key:EidolithSceneTuple.Key,scene:ByteArray,
                                frame:EidolithExpeditionFrame):IntArray? {
        if(key!=frame.key) { backendReject("EXPEDITION_SUBMIT_SCOPE_MISMATCH");return null }
        val proof=ByteArray(key.width*key.height*4)
        val visual=frame.visualBytes()
        val ok=if(route==Backend.VULKAN) {
            val result=try {
                EidolithVulkanSceneSession.nativePresentExpedition(scene,visual,proof,ticket.generation,
                    key.worldGeneration,key.viewportRevision,key.frameRevision,key.artEpoch,ticket.serial)
            } catch(_:LinkageError) { backendReject("EXPEDITION_VULKAN_PAIR_ABI_NOT_LINKED");return null }
            recordVulkanTrace(ticket.generation,ticket.serial)
            if(result!=1) lastBackendFailure="EXPEDITION_VULKAN_SUBMISSION_REJECTED"
            result==1
        } else {
            val result=try {
                EidolithAngleNative.submitExpedition(ticket.serial,ticket.generation,key.worldGeneration,
                    key.viewportRevision,key.frameRevision,key.artEpoch,scene,visual,proof)
            } catch(_:LinkageError) { backendReject("EXPEDITION_ANGLE_PAIR_ABI_NOT_LINKED");return null }
            if(result!=EidolithAngleNative.Submit.EGL_QUEUED_ONLY)
                lastBackendFailure=EidolithAngleNative.latestFailure?.name ?: "EXPEDITION_ANGLE_SUBMISSION_REJECTED"
            result==EidolithAngleNative.Submit.EGL_QUEUED_ONLY
        }
        return if(ok)rgbaArgb(proof) else null
    }
    /** UI: verify a real current TextureView consumer copy, never a bare queue callback. */
    fun sample(view:TextureView,ticket:Ticket):EidolithStrictQaSurface.Sample {
        lastConsumerDiff=null
        fun reject(reason:String):EidolithStrictQaSurface.Sample { lastConsumerProbe=reason;return EidolithStrictQaSurface.Sample.RETRY }
        val proof=evidence?.takeIf { it.ticket==ticket } ?: return reject("NO_CURRENT_GPU_EVIDENCE")
        val expected=proof.pixels
        if(proof.trace!=null&&!EidolithStrictPixelProof.geometry(proof.trace,ticket.generation,ticket.serial)) {
            lastConsumerPolicy="VULKAN_GEOMETRY_REJECTED"
            return reject("CONSUMER_GEOMETRY_REJECTED")
        }
        if(!view.isAvailable||expected.size!=192*128)return reject("CONSUMER_NOT_AVAILABLE")
        val normalized=route==Backend.VULKAN &&
            EidolithStrictPixelProof.normalizedVulkan(proof.trace,ticket.generation,ticket.serial)
        val limit=if(route==Backend.GLES_ANGLE)2 else if(normalized)1 else 0
        lastConsumerPolicy=when {
            normalized -> EidolithStrictPixelProof.LABEL
            route==Backend.VULKAN -> "VULKAN_EXACT_RGB"
            else -> "ANGLE_RGB2"
        }
        val copy=view.getBitmap(192,128) ?: return reject("CONSUMER_COPY_UNAVAILABLE")
        try {
            val actual=IntArray(expected.size)
            copy.getPixels(actual,0,192,0,0,192,128)
            when(EidolithStrictPixelProof.compare(expected,actual,limit,lastObserved,lastObservedActual,lastObservedLimit)) {
                EidolithStrictPixelProof.Verdict.PRIOR_ONLY -> {
                    lastConsumerProbe="RETAINED_PRIOR_IMAGE_NO_NEW_PROOF"
                    return EidolithStrictQaSurface.Sample.PRIOR_IMAGE
                }
                EidolithStrictPixelProof.Verdict.AMBIGUOUS, EidolithStrictPixelProof.Verdict.MISMATCH -> {
                    lastConsumerDiff=EidolithQaPixelDiff.summarize(expected,actual,192,128)
                    return reject(if(lastConsumerDiff?.maxRgbDelta?.let { it<=limit }==true)
                        "CONSUMER_AMBIGUOUS_OR_UNSUITABLE" else "CONSUMER_PIXEL_MISMATCH")
                }
                EidolithStrictPixelProof.Verdict.NEW -> Unit
            }
            lastConsumerProbe="MATCHED"
            lastConsumerAcceptedMax=EidolithStrictPixelProof.maxRgbDelta(expected,actual)
            lastObservedActual=actual
            lastObserved=expected
            lastObservedLimit=limit
            return EidolithStrictQaSurface.Sample.NEW_IMAGE
        } finally { copy.recycle() }
    }
    override fun acknowledge(ticket:Ticket)=evidence?.ticket==ticket&&
        (route==Backend.GLES_ANGLE||EidolithVulkanSceneSession.nativeAcknowledge(ticket.generation,ticket.serial)==1)
    override fun discardUnobserved(ticket:Ticket)=evidence?.ticket==ticket&&
        (route==Backend.GLES_ANGLE||EidolithVulkanSceneSession.nativeDiscardUnobserved(ticket.generation,ticket.serial)==1)
    override fun closeRetired(generation:Long):Boolean {
        if(uncertain)return false
        if(!open)return true
        if(route==Backend.GLES_ANGLE)return EidolithAngleNative.close(generation)==EidolithAngleNative.Close.RETIRED
        if(!linked || (submitted && !BuildConfig.EIDOLITH_STRICT_DUAL_QA)) return false
        // Only the exact strict variant links the native present-fence owner, which
        // certifies retirement. Poll only on the dedicated native worker; failure
        // or ambiguity retains the old surface, never authorizes another route.
        val deadline=SystemClock.uptimeMillis()+240L
        do {
            val result=EidolithVulkanSceneSession.nativeClose(generation)
            if(result==1)return true
            if(!submitted||result!=-1)return false
            SystemClock.sleep(12L)
        } while(SystemClock.uptimeMillis()<deadline)
        return false
    }
    private fun rgbaArgb(v:ByteArray):IntArray=IntArray(v.size/4) { i ->
        val n=i*4
        ((v[n+3].toInt() and 255) shl 24) or ((v[n].toInt() and 255) shl 16) or
            ((v[n+1].toInt() and 255) shl 8) or (v[n+2].toInt() and 255)
    }
    private fun angleReference(packet:ByteArray,k:EidolithSceneTuple.Key,atlas:ByteArray):IntArray? {
        val b=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        val out=IntArray(k.width*k.height){0xff0d0a1a.toInt()}
        fun paint(x:Int,y:Int,w:Int,h:Int,ink:(Int,Int,Int)->Int) {
            for(py in maxOf(0,y) until minOf(k.height,y+h))
                for(px in maxOf(0,x) until minOf(k.width,x+w)) {
                    val i=py*k.width+px;out[i]=ink(px-x,py-y,out[i])
                }
        }
        fun solid(x:Int,y:Int,w:Int,h:Int,c:Int)=paint(x,y,w,h){_,_,_->c}
        val dark=0xff24173b.toInt();val blue=0xff4a8fb3.toInt();val gold=0xfff7b057.toInt()
        b.position(76);val count=b.int
        repeat(count) {
            val l=b.int;val t=b.int;val r=b.int;val bot=b.int
            if(r<=l||bot<=t||r-l!=bot-t||(r-l)%8!=0)return null
            val pitch=(r-l)/8
            repeat(64) { j ->
                val id=b.int
                if(id !in -1..239)return null
                if(id>=0)paint(l+j%8*pitch,t+j/8*pitch,pitch,pitch){x,y,back->
                    val sx=((2*x+1)*24)/(2*pitch);val sy=((2*y+1)*24)/(2*pitch)
                    val at=((id/16*24+sy)*384+id%16*24+sx)*4
                    val inv=255-(atlas[at+3].toInt() and 255)
                    fun blend(i:Int,s:Int)=minOf(255,(atlas[at+i].toInt() and 255)+((back ushr s and 255)*inv+127)/255)
                    0xff000000.toInt() or (blend(0,16) shl 16) or (blend(1,8) shl 8) or blend(2,0)
                }
            }
        }
        val x=b.int;val y=b.int;val w=b.int;val h=b.int
        val hp=b.int;val max=b.int;val actor=b.int
        if(actor==1) {
            solid(x,y,w,h,dark)
            if(w>=4&&h>=6){solid(x+1,y+h/3,w-2,h-h/3-1,blue);solid(x+w/2,y+1,1,1,gold)}
        }
        val ax=b.int;val ay=b.int;val aim=b.int
        if(aim==1){solid(ax-6,ay,4,1,gold);solid(ax+3,ay,4,1,gold);solid(ax,ay-6,1,4,gold);solid(ax,ay+3,1,4,gold)}
        val width=minOf(68,k.width-16)
        solid(8,8,width,8,dark);solid(9,9,((width-2).toLong()*hp/max).toInt(),6,blue)
        return out
    }
}
