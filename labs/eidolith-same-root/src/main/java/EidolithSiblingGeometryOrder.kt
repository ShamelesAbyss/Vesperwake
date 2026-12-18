// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.DataSpace
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Looper
import android.view.AttachedSurfaceControl
import android.view.SurfaceControl
import android.view.View

/**
 * Diagnostic caller only; no buffer allocation, GPU write, wait, release callback,
 * or renderer authority. At most two successive one-shot terrain publications.
 * Caller must independently prove exact pose, source validity and safe retirement.
 */
internal class EidolithSiblingGeometryOrder private constructor(
    private val decor:View,
    private val root:AttachedSurfaceControl,
    private val pose:DiagnosticSiblingPose,
    private val fixedBackground:HardwareBuffer,
    private val fixedOverlay:HardwareBuffer,
    private val terrains:List<HardwareBuffer>,
    private val layers:List<SurfaceControl>,
) {
    companion object {
        // Public HardwareBuffer.getId is API 34. Do not trust wrapper identity.
        private const val MIN_SDK=34
        private val requires=HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_COMPOSER_OVERLAY
        private val order=listOf("background" to 10,"terrain" to 20,"late-overlay" to 30)
        fun prepare(decor:View, pose:DiagnosticSiblingPose, background:HardwareBuffer,
                    terrain0:HardwareBuffer, terrain1:HardwareBuffer, overlay:HardwareBuffer):EidolithSiblingGeometryOrder? {
            check(Looper.myLooper()===Looper.getMainLooper())
            if(Build.VERSION.SDK_INT<MIN_SDK || !pose.valid() || !sameGeometry(decor,pose.geometry)) return null
            val root=decor.rootSurfaceControl ?: return null
            val all=listOf(background,terrain0,terrain1,overlay)
            if(!all.all { valid(it,pose.geometry) } || all.map { it.id }.distinct().size!=4) return null
            val layers=mutableListOf<SurfaceControl>()
            try {
                order.forEach { (label,_) ->
                    val own=SurfaceControl.Builder().setName("Eidolith diagnostic $label")
                        .setHidden(true).setOpaque(false).setFormat(PixelFormat.RGBA_8888).build()
                    layers.add(own)
                    check(own.isValid)
                }
            } catch(e:RuntimeException) {
                layers.forEach { it.release() } // none was parented/submitted
                return null
            }
            return EidolithSiblingGeometryOrder(decor,root,pose,background,overlay,listOf(terrain0,terrain1),layers)
        }
        private fun sameGeometry(decor:View,g:DiagnosticSiblingGeometry):Boolean {
            // No PopupWindow, SurfaceView hole, separate coordinate root, View matrix,
            // or assumption that this Java check proves the composed screen mapping.
            if(decor!==decor.rootView || !decor.isAttachedToWindow || !decor.isHardwareAccelerated ||
                !decor.isShown || !decor.hasWindowFocus() || !decor.matrix.isIdentity ||
                decor.width!=g.rootW || decor.height!=g.rootH || decor.scrollX!=0 || decor.scrollY!=0) return false
            val local=IntArray(2)
            decor.getLocationInWindow(local)
            return local[0]==0 && local[1]==0
        }
        private fun valid(b:HardwareBuffer,g:DiagnosticSiblingGeometry)= !b.isClosed &&
            b.width==g.w && b.height==g.h && b.layers==1 && b.format==HardwareBuffer.RGBA_8888 &&
            b.usage and requires==requires && b.id!=0L
    }

    enum class Submission { HOLD, QUEUED_NOT_OBSERVED }
    private val serial=DiagnosticSiblingUse()
    private var attached=false
    private var possiblySubmitted=false
    private var disposed=false
    private var witnessStage=0
    private fun validCurrent(now:DiagnosticSiblingPose):Boolean {
        check(Looper.myLooper()===Looper.getMainLooper())
        return !disposed && now==pose && sameGeometry(decor,pose.geometry) &&
            decor.rootSurfaceControl===root && layers.all { it.isValid }
    }
    /**
     * Caller attests same frozen scene, independent geometry calibration and
     * that all producer writes are complete. Unknown proof => no transaction.
     * Never reuse a terrain slot, including after ambiguous submissions.
     */
    fun show(now:DiagnosticSiblingPose, slot:Int,
             independentGeometryAndReadyProof:Boolean, previousPresentationObserved:Boolean=false):Submission {
        if(!validCurrent(now) || slot !in terrains.indices || !listOf(fixedBackground,terrains[slot],fixedOverlay)
                .all { valid(it,pose.geometry) } || !serial.propose(slot,independentGeometryAndReadyProof,previousPresentationObserved)) return Submission.HOLD
        val g=pose.geometry
        val buffers=listOf(fixedBackground,terrains[slot],fixedOverlay)
        val tx=SurfaceControl.Transaction()
        var handedOff=false
        try {
            for(i in layers.indices) {
                val layer=layers[i]
                if(!attached) {
                    val reparent=root.buildReparentTransaction(layer)
                    if(reparent==null) { serial.poison(); return Submission.HOLD }
                    reparent.use { tx.merge(it) }
                    tx.setLayer(layer,order[i].second)
                        .setPosition(layer,g.x.toFloat(),g.y.toFloat())
                        .setCrop(layer,Rect(g.clipL,g.clipT,g.clipR,g.clipB))
                        .setDataSpace(layer,DataSpace.DATASPACE_SRGB)
                        .setOpaque(layer,false)
                }
                // Background and overlay are unchanged immutable buffers after initial
                // latch: don't resubmit them. Publish all three together the first time.
                if(!attached || i==1) tx.setBuffer(layer,buffers[i])
                tx.setVisibility(layer,true)
            }
            // After this edge a framework failure is ambiguous: never reuse/close
            // any surface/buffer based on return, timeout or an exception alone.
            handedOff=true
            possiblySubmitted=true
            if(!root.applyTransactionOnDraw(tx)) { serial.poison(); return Submission.HOLD }
            attached=true
            decor.invalidate()
            return Submission.QUEUED_NOT_OBSERVED
        } catch(e:RuntimeException) {
            serial.poison()
            return Submission.HOLD
        } finally {
            if(!handedOff) tx.close()
        }
    }

    enum class WitnessMask { WITHOUT_LATE, WITHOUT_BACKGROUND, ALL }
    /** Visibility only, one strictly bounded sequence. No writes or setBuffer. */
    fun witnessMask(now:DiagnosticSiblingPose, mask:WitnessMask, previousDisplayObserved:Boolean):Submission {
        if(!validCurrent(now) || !attached || !previousDisplayObserved ||
            witnessStage!=mask.ordinal || !serial.controlsAllowed()) return Submission.HOLD
        val tx=SurfaceControl.Transaction()
        var handedOff=false
        witnessStage++
        try {
            tx.setVisibility(layers[0],mask!=WitnessMask.WITHOUT_BACKGROUND)
                .setVisibility(layers[1],true)
                .setVisibility(layers[2],mask!=WitnessMask.WITHOUT_LATE)
            handedOff=true
            if(!root.applyTransactionOnDraw(tx)) { serial.poison(); return Submission.HOLD }
            decor.invalidate()
            return Submission.QUEUED_NOT_OBSERVED
        } catch(e:RuntimeException) {
            serial.poison()
            return Submission.HOLD
        } finally {
            if(!handedOff) tx.close()
        }
    }
    /** The steady fallback Canvas must already be witnessed below this same clip. */
    fun concealAll(now:DiagnosticSiblingPose, canvasAlreadyPresentBelow:Boolean):Submission {
        if(!validCurrent(now) || !possiblySubmitted || !serial.mayConceal(canvasAlreadyPresentBelow)) return Submission.HOLD
        val tx=SurfaceControl.Transaction()
        var handedOff=false
        try {
            layers.forEach { tx.setVisibility(it,false) }
            handedOff=true
            if(!root.applyTransactionOnDraw(tx)) return Submission.HOLD
            decor.invalidate()
            return Submission.QUEUED_NOT_OBSERVED
        } catch(e:RuntimeException) {
            return Submission.HOLD
        } finally {
            if(!handedOff) tx.close()
        }
    }

    /**
     * Caller owns retirement. This deliberately does not release OS handles or
     * close AHBs after hide: hide isn't a consumer completion fence.
     */
    fun abandonWithoutDestroying() {
        check(Looper.myLooper()===Looper.getMainLooper())
        disposed=true
        serial.poison()
    }
}
