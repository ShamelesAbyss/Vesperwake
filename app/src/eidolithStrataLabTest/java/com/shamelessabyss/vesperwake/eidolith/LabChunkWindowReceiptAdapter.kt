// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Looper
import java.nio.ByteBuffer
import java.security.MessageDigest
import com.shamelessabyss.vesperwake.eidolith.StrictChunkWindowWitness.Bounds
import com.shamelessabyss.vesperwake.eidolith.StrictChunkWindowWitness.Receipt
import com.shamelessabyss.vesperwake.eidolith.StrictChunkWindowWitness.Route

/**
 * Test-only bridge used by the old test endpoint wrapper, not the app renderer.
 * Feed existing warm/native post-composition parity hooks and actual end-of-terrain
 * completion callback. Constructor is not referenced by stock app or a28 runner.
 */
internal class LabChunkWindowReceiptAdapter(
    private val admission: LabAdmission,
) : StrictChunkWindowWitness.Adapter {
    /**
     * Caller provides this only after verifying exact export-enabled isolated APK
     * and explicit runtime test selector. The bank hash is actual canonical packed
     * RGBA bytes, not asset name, art epoch, or hard-coded output.
     * The live fixture identity is Field instance + seed-8 WorldLane load, not a user save.
     */
    class LabAdmission internal constructor(
        val liveFixtureWorld: Any,
        val hardwareSurface: Any,
        val packedAtlasSha256: String,
        val explicitExportOnlyBuildVerified: Boolean,
        val disposableX86QemuVerified: Boolean,
        val selectedTestExplicitly: Boolean,
        val expectedChunkPixels: Int
    ) {
        init { require(packedAtlasSha256.matches(Regex("[0-9a-f]{64}")) &&
            expectedChunkPixels in 1..1024) }
    }
    companion object {
        /** Call on fixture worker with the exact read-only bank bytes passed to JNI. */
        fun hashCanonicalBank(premultipliedSrgbRgba:ByteBuffer):String {
            check(premultipliedSrgbRgba.isDirect && premultipliedSrgbRgba.isReadOnly &&
                premultipliedSrgbRgba.position()==0 && premultipliedSrgbRgba.remaining()==384*360*4)
            val hash=MessageDigest.getInstance("SHA-256")
            hash.update(premultipliedSrgbRgba.asReadOnlyBuffer())
            return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }
    }
    private class Selection(val worldScope:Any,val key:Long,val desc:IntArray,val dst:Bounds,
                            val clip:Bounds,val x:Int,val y:Int)
    private var mode:Route?=null
    private var scope:Any?=null
    private var chosen:Selection?=null
    private var readyExport:Selection?=null
    private val readyWarmCandidates=LinkedHashMap<Long,IntArray>()
    private var staged:Receipt?=null
    private var latest:Receipt?=null
    private var serial=0L
    private var continuous=0L
    private var invalidated=false

    override fun selectExplicitly(route:Route):Boolean {
        ownerThread()
        if(!admission.explicitExportOnlyBuildVerified || !admission.disposableX86QemuVerified ||
            !admission.selectedTestExplicitly || invalidated) return false
        if(route==Route.OFFSCREEN_EXPORT && chosen==null) return false
        mode=route
        gap()
        return true
    }
    override fun committedSubject():Receipt? { ownerThread(); return latest }

    fun begin(scope:Any) {
        ownerThread()
        if(this.scope!=null && this.scope!==scope) invalidated=true
        this.scope=scope
        gap()
    }

    /**
     * Pass the actual immutable hardware bitmap from the verified export-only native
     * lease after nativePoll READY and nativeTake. Route log alone supplies nothing.
     * Keep native off in Canvas phases and for every nonselected chunk.
     */
    fun gateLookup(scope:Any,key:Long,canonical:IntArray,nativeReady:Bitmap?):Bitmap? {
        ownerThread()
        if(invalidated || this.scope!==scope || nativeReady==null || nativeReady.isRecycled ||
            nativeReady.config!=Bitmap.Config.HARDWARE || nativeReady.width!=admission.expectedChunkPixels ||
            nativeReady.height!=admission.expectedChunkPixels) return null
        val subject=chosen
        if(subject==null && mode==Route.WARM_CANVAS && readyWarmCandidates.size<32) {
            readyWarmCandidates[key]=canonical.copyOf()
            return null // Own the warm Canvas bookend even with a ready offscreen candidate.
        }
        if(subject==null || mode!=Route.OFFSCREEN_EXPORT || subject.worldScope!==scope ||
            subject.key!=key || !subject.desc.contentEquals(canonical)) return null
        readyExport=subject
        return nativeReady
    }

    /** Existing observedChunk hook must fire only after actual drawBitmap, Canvas cache warm or native. */
    fun receipt(scope:Any,key:Long,ids:IntArray,dst:Rect,clip:Rect,x:Int,y:Int,native:Boolean) {
        ownerThread()
        val route=mode ?: return
        if(invalidated || this.scope!==scope || native!=(route==Route.OFFSCREEN_EXPORT) ||
            dst.isEmpty || clip.isEmpty || !Rect.intersects(dst,clip)) return
        val candidate=chosen ?: run {
            if(native || ids.size!=64 || ids.none { it==-1 } || ids.none { it>=0 } ||
                readyWarmCandidates[key]?.contentEquals(ids)!=true) return
            Selection(scope,key,ids.copyOf(),dst.bounds(),clip.bounds(),x,y).also { chosen=it }
        }
        if(candidate.worldScope!==scope || candidate.key!=key || !candidate.desc.contentEquals(ids) ||
            candidate.dst!=dst.bounds() || candidate.clip!=clip.bounds() || candidate.x!=x || candidate.y!=y) return
        if(native && readyExport!==candidate) return
        check(serial<Long.MAX_VALUE)
        staged=Receipt(++serial,continuous,scope,admission.hardwareSurface,admission.liveFixtureWorld,key,
            ids,admission.packedAtlasSha256,candidate.dst,candidate.clip,x,y,route,native)
    }

    /**
     * Call exactly once at actual end of each eligible Field terrain draw before a
     * frame-commit callback. Every draw without the selected matching receipt is an
     * invalidation, not permission to use the previous frame's cached evidence.
     */
    fun sealDraw(visibleGpu:Int,gpu:Int,warmCanvasHits:Int) {
        ownerThread()
        val picked=staged
        val consistent=when(picked?.route) {
            Route.WARM_CANVAS -> visibleGpu==0 && gpu==0 && warmCanvasHits>0
            Route.OFFSCREEN_EXPORT -> visibleGpu==1 && gpu==1
            null -> false
        }
        if(consistent) latest=picked else gap()
        staged=null
        readyExport=null
        readyWarmCandidates.clear()
    }

    fun observationGap() { ownerThread(); gap() }

    fun retire(scope:Any) {
        ownerThread()
        if(this.scope!==scope) return
        if(chosen!=null) invalidated=true
        this.scope=null
        gap()
    }

    private fun gap() {
        check(continuous<Long.MAX_VALUE)
        continuous++
        latest=null
        staged=null
        readyExport=null
        readyWarmCandidates.clear()
    }
    private fun Rect.bounds()=Bounds(left,top,right,bottom)
    private fun ownerThread() { check(Looper.myLooper()==Looper.getMainLooper()) }
}
