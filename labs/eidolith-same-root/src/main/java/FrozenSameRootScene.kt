// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.View

internal enum class FrozenSceneStep {
    A0, B, WITHOUT_LATE, WITHOUT_BACKGROUND, RESTORED, A1
}
/** Bounded phase witness only. A failed capture cannot advance or relabel the sequence. */
internal class FrozenSceneSequence {
    private var next=0
    private var terminal=false
    fun note(step:FrozenSceneStep, matched:Boolean):Boolean {
        if(terminal) return false
        if(FrozenSceneStep.entries.getOrNull(next)!=step || !matched) {
            if(!complete()) terminal=true
            return false
        }
        next++
        return true
    }
    fun complete()=!terminal && next==FrozenSceneStep.entries.size
}
/**
 * External strict root lane owns these checks. In particular an
 * onDraw/queued result alone is not the independent root-buffer observation.
 * This interface deliberately contains no production Activity, root start,
 * HOME, login, or lifecycle policy and cannot create a ready root.
 */
internal interface FrozenRootDriver {
    val decor:View
    fun <T> main(action:()->T):T
    data class Origin(val x:Int,val y:Int,val display:Int)
    /** Non-null only while the same sealed readiness witness remains current. */
    fun revalidate(pose:DiagnosticSiblingPose):Origin?
    /** Callback runs within the same UI action as the sibling transaction. */
    fun selectUnderlay(bitmap:Bitmap?)
    fun awaitBlackRootWithNativeVisible(pose:DiagnosticSiblingPose,timeoutMs:Long):Boolean
    /** Must attest the exact existing Canvas root buffer, not merely its requested state. */
    fun awaitPreparedUnderlay(pose:DiagnosticSiblingPose, bitmap:Bitmap, timeoutMs:Long):Boolean
}
/** Four borrowed immutable test textures; never recycle, write, wait or replace in this lane. */
internal class FrozenImmutableInputs(
    val background:HardwareBuffer, val terrain0:HardwareBuffer,
    val terrain1:HardwareBuffer, val front:HardwareBuffer,
    /** Each role/ID is the exact fixture bytes prepared by a separately qualified stage. */
    private val validateOnOwner:(ApprovedPlanes, DiagnosticSiblingPose, LongArray)->Boolean,
) {
    fun externalsVerified(planes:ApprovedPlanes, pose:DiagnosticSiblingPose):Boolean {
        val all=listOf(background,terrain0,terrain1,front)
        if(all.any { it.isClosed }) return false
        val ids=all.map { it.id }.toLongArray()
        return ids.all { it!=0L } && ids.toSet().size==4 && validateOnOwner(planes,pose,ids)
    }
}

/**
 * Test-only orchestration. Screenshots exist only for an immediate exact row
 * comparison; there is no file, recorder, adb call, or external transport.
 */
internal class FrozenSameRootScene(private val instrument:Instrumentation, private val driver:FrozenRootDriver) {
    private class Nonpass(val phase:String):RuntimeException()
    private fun need(ok:Boolean,phase:String) {if(!ok) throw Nonpass(phase)}
    fun verify(p:DiagnosticSiblingPose, inputs:FrozenImmutableInputs, planes:ApprovedPlanes):String {
        check(Looper.myLooper()!==Looper.getMainLooper())
        var layers:EidolithSiblingGeometryOrder?=null
        try {
            need(instrument.targetContext.packageName=="com.shamelessabyss.eidolith.syntheticlayer" &&
                Build.VERSION.SDK_INT>=34 && Build.HARDWARE in setOf("ranchu","goldfish"),"NONPASS_ISOLATED_DEVICE")
            val g=p.geometry
            // Clip and local translation are already baked into 974×654 approved planes.
            need(p.valid() && g.w==974 && g.h==654 && g.clipL==0 && g.clipT==0 && g.clipR==g.w &&
                g.clipB==g.h && g.logicalBytes==10_191_936L && p.world==1L && p.terrainEpoch==0L,
                "NONPASS_PINNED_CANVAS_FIXTURE")
            val origin=driver.revalidate(p) ?: throw Nonpass("NONPASS_ROOT_READINESS")
            need(origin.display==0,"NONPASS_WRONG_DISPLAY")
            need(inputs.externalsVerified(planes,p),"NONPASS_IMMUTABLE_INPUTS")
            val seq=FrozenSceneSequence()
            fun exactScope()=driver.revalidate(p)==origin
            fun observe(step:FrozenSceneStep, expected:Bitmap) {
                val matched=awaitVisible(p,origin,expected)
                need(seq.note(step,matched),"NONPASS_COMPOSITED_${step.name}")
            }
            val outstanding=driver.main {
                need(exactScope(),"NONPASS_ROOT_READINESS")
                driver.selectUnderlay(planes.a0)
                EidolithSiblingGeometryOrder.prepare(driver.decor,p,inputs.background,inputs.terrain0,inputs.terrain1,inputs.front)
                    ?: throw Nonpass("NONPASS_SIBLING_ADMISSION")
            }
            layers=outstanding
            observe(FrozenSceneStep.A0,planes.a0)
            driver.main {
                need(exactScope(),"NONPASS_SCOPE_CHANGED")
                driver.selectUnderlay(null) // black. Hidden siblings must not reveal the old full Canvas during B.
                need(outstanding.show(p,0,true)==EidolithSiblingGeometryOrder.Submission.QUEUED_NOT_OBSERVED,
                    "NONPASS_GROUP_SUBMISSION")
            }
            observe(FrozenSceneStep.B,planes.a0)
            need(driver.awaitBlackRootWithNativeVisible(p,1200),"NONPASS_ROOT_COPY_INDEPENDENCE")
            // No buffer resubmission or memory writes: only visibility changes.
            fun toggle(mask:EidolithSiblingGeometryOrder.WitnessMask, step:FrozenSceneStep, ref:Bitmap) {
                driver.main {
                    need(exactScope(),"NONPASS_SCOPE_CHANGED")
                    need(outstanding.witnessMask(p,mask,true)==EidolithSiblingGeometryOrder.Submission.QUEUED_NOT_OBSERVED,
                        "NONPASS_CONTROL_SUBMISSION")
                }
                observe(step,ref)
            }
            toggle(EidolithSiblingGeometryOrder.WitnessMask.WITHOUT_LATE,FrozenSceneStep.WITHOUT_LATE,planes.withoutFront)
            toggle(EidolithSiblingGeometryOrder.WitnessMask.WITHOUT_BACKGROUND,FrozenSceneStep.WITHOUT_BACKGROUND,planes.withoutBackground)
            toggle(EidolithSiblingGeometryOrder.WitnessMask.ALL,FrozenSceneStep.RESTORED,planes.a0)
            driver.main {
                need(exactScope(),"NONPASS_SCOPE_CHANGED")
                driver.selectUnderlay(planes.a1)
            }
            need(driver.awaitPreparedUnderlay(p,planes.a1,1200),"NONPASS_FALLBACK_UNDERLAY_UNOBSERVED")
            driver.main {
                need(exactScope(),"NONPASS_SCOPE_CHANGED")
                need(outstanding.concealAll(p,true)==EidolithSiblingGeometryOrder.Submission.QUEUED_NOT_OBSERVED,
                    "NONPASS_GROUP_CONCEAL")
            }
            observe(FrozenSceneStep.A1,planes.a1)
            need(seq.complete(),"NONPASS_SEQUENCE")
            return "PASS_SAME_ROOT_ORDERED_COMPOSITOR; A0/B/A1 and independent actor/AIR controls observed; no ownership or reuse result"
        } catch(f:Nonpass) { return f.phase }
          catch(_:RuntimeException) { return "NONPASS_PUBLIC_PLATFORM" }
          catch(_:LinkageError) { return "NONPASS_PUBLIC_PLATFORM" }
        finally { layers?.let { driver.main { it.abandonWithoutDestroying() } } }
    }
    private fun awaitVisible(p:DiagnosticSiblingPose, pinned:FrozenRootDriver.Origin, ref:Bitmap):Boolean {
        val g=p.geometry
        val expected=Bitmap.createBitmap(g.w,g.h,Bitmap.Config.ARGB_8888).apply { density=Bitmap.DENSITY_NONE }
        val cv=Canvas(expected)
        cv.drawColor(Color.BLACK)
        cv.drawBitmap(ref,0f,0f,Paint().apply { isAntiAlias=false;isFilterBitmap=false;isDither=false })
        val row=IntArray(g.w)
        val want=IntArray(g.w)
        val limit=SystemClock.uptimeMillis()+2000
        try {
            repeat(8) {
                if(SystemClock.uptimeMillis()>=limit || driver.revalidate(p)!=pinned) return false
                val image=instrument.uiAutomation.takeScreenshot()
                if(image!=null) {
                    try {
                        if(pinned.x<0 || pinned.y<0 || pinned.x>image.width-g.w || pinned.y>image.height-g.h)
                            return false
                        val equal=(0 until g.h).all { y->
                            image.getPixels(row,0,g.w,pinned.x,pinned.y+y,g.w,1)
                            expected.getPixels(want,0,g.w,0,y,g.w,1)
                            row.contentEquals(want)
                        }
                        if(equal && driver.revalidate(p)==pinned) return true
                    } finally { image.recycle() } // private CPU screenshot only, never a submitted plane/AHB
                }
                SystemClock.sleep(50)
            }
            return false
        } finally { expected.recycle() } // private CPU compare scratch, never bound to Android hardware
    }
}
