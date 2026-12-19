// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith
import android.content.res.AssetManager
import android.os.SystemClock
import com.shamelessabyss.vesperwake.BuildConfig
import android.view.Surface
import android.view.TextureView
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank
import com.shamelessabyss.vesperwake.core.EidolithQaPixelDiff
import com.shamelessabyss.vesperwake.core.EidolithSceneTuple
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Backend
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Ticket
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object EidolithVulkanSceneSession {
    @JvmStatic external fun nativeOpen(surface:Surface,scene:ByteArray,art:ByteBuffer,g:Long,w:Long,v:Long,f:Long,e:Long):Int
    @JvmStatic external fun nativePresent(scene:ByteArray,proof:ByteArray,g:Long,w:Long,v:Long,f:Long,e:Long,serial:Long):Int
    @JvmStatic external fun nativeAcknowledge(g:Long,serial:Long):Int
    @JvmStatic external fun nativeClose(g:Long):Int
}

/** Exact candidate slice only; this does not certify full legacy scene parity or scanout. */
internal class EidolithStrictQaBackend(
    override val route:Backend,private val assets:AssetManager,
    override val sliceAvailable:Boolean,private val directNeverOpenedOrRetired:Boolean
):EidolithStrictQaSurface.NativeBackend {
    private class Evidence(val ticket:Ticket,val pixels:IntArray)
    @Volatile private var evidence:Evidence?=null
    private var lastObserved:IntArray?=null // UI only.
    var lastConsumerProbe="NOT_SAMPLED"
        private set
    var lastConsumerDiff:EidolithQaPixelDiff.Summary?=null
        private set
    private var bank:ByteArray?=null
    private var open=false
    private var submitted=false
    private var uncertain=false
    private var linked=false
    private fun key(bytes:ByteArray):EidolithSceneTuple.Key? {
        if(bytes.size<68)return null
        val b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.position(8)
        return EidolithSceneTuple.Key(b.long,b.long,b.long,b.long,b.long,b.int,b.int)
            .takeIf { EidolithSceneTuple.matches(bytes,it) }
    }
    override fun open(surface:Surface,generation:Long,width:Int,height:Int,initial:ByteArray):Boolean {
        val k=key(initial) ?: return false
        if(k.surfaceGeneration!=generation||k.width!=width||k.height!=height||!surface.isValid)return false
        val bankBuffer=EidolithTerrainTileBank.prepare(assets).pixels()
        if(route==Backend.VULKAN) {
            linked=try { System.loadLibrary("vesper_wsi");true }catch(_:LinkageError){false}
            if(!linked)return false
            open=EidolithVulkanSceneSession.nativeOpen(surface,initial,bankBuffer,generation,k.worldGeneration,
                k.viewportRevision,k.frameRevision,k.artEpoch)==1
        } else {
            val bytes=ByteArray(bankBuffer.remaining()).also { bankBuffer.get(it) }
            bank=bytes
            val result=EidolithAngleNative.open(surface,generation,k.artEpoch,width,height,bytes,directNeverOpenedOrRetired)
            uncertain=result==EidolithAngleNative.Open.QUARANTINED
            open=result==EidolithAngleNative.Open.OPENED_NO_PRESENT
        }
        return open
    }
    override fun queue(ticket:Ticket,packet:ByteArray):Boolean {
        evidence=null
        val k=key(packet) ?: return false
        if(!open||k.surfaceGeneration!=ticket.generation||ticket.backend!=route)return false
        submitted=true
        val rgba=if(route==Backend.VULKAN) {
            val pixels=ByteArray(k.width*k.height*4)
            if(EidolithVulkanSceneSession.nativePresent(packet,pixels,ticket.generation,k.worldGeneration,
                    k.viewportRevision,k.frameRevision,k.artEpoch,ticket.serial)!=1)return false
            rgbaArgb(pixels)
        } else {
            val expected=angleReference(packet,k,bank ?: return false) ?: return false
            if(EidolithAngleNative.submit(ticket.serial,ticket.generation,k.worldGeneration,k.viewportRevision,
                    k.frameRevision,k.artEpoch,packet)!=EidolithAngleNative.Submit.EGL_QUEUED_ONLY)return false
            expected
        }
        evidence=Evidence(ticket,rgba)
        return true
    }
    /** UI: verify a real current TextureView consumer copy, never a bare queue callback. */
    fun sample(view:TextureView,ticket:Ticket):Boolean {
        lastConsumerDiff=null
        fun reject(reason:String):Boolean { lastConsumerProbe=reason;return false }
        val expected=evidence?.takeIf { it.ticket==ticket }?.pixels ?: return reject("NO_CURRENT_GPU_EVIDENCE")
        if(!view.isAvailable||expected.size!=192*128)return reject("CONSUMER_NOT_AVAILABLE")
        if(lastObserved?.contentEquals(expected)==true)return reject("UNCHANGED_EXPECTED_IMAGE")
        val copy=view.getBitmap(192,128) ?: return reject("CONSUMER_COPY_UNAVAILABLE")
        try {
            val actual=IntArray(expected.size)
            copy.getPixels(actual,0,192,0,0,192,128)
            val tolerance=if(route==Backend.VULKAN)0 else 2
            if(!actual.indices.all { i ->
                actual[i] ushr 24==255&&(0..2).all { shift ->
                    kotlin.math.abs((actual[i] ushr (8*shift) and 255)-(expected[i] ushr (8*shift) and 255))<=tolerance
                }
            }) {
                lastConsumerDiff=EidolithQaPixelDiff.summarize(expected,actual,192,128)
                return reject("CONSUMER_PIXEL_MISMATCH")
            }
            lastConsumerProbe="MATCHED"
            lastObserved=expected
            return true
        } finally { copy.recycle() }
    }
    override fun acknowledge(ticket:Ticket)=evidence?.ticket==ticket&&
        (route==Backend.GLES_ANGLE||EidolithVulkanSceneSession.nativeAcknowledge(ticket.generation,ticket.serial)==1)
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
