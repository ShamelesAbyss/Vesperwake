// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.util.concurrent.atomic.AtomicReference

/** In-memory stage only. No report, file, phone identifier, permission, or clock-time is emitted. */
internal class EidolithOwnerNativeEditReceipt private constructor(private val ordinal:Long):EidolithOwnerEditObserver {
    // The target witness is emitted only by the actual same-frame hardware bitmap draw.
    private sealed interface Phase {
        data object Waiting:Phase
        data class Baseline(val tick:Long):Phase
        data class Mined(val baseline:Baseline,val edit:EidolithOwnerEditObserver.Edit):Phase
        data class Checked(val value:EidolithOwnerEditObserver.Partial):Phase
        data object Revoked:Phase
    }
    private val phase=AtomicReference<Phase>(Phase.Waiting)
    override fun wantsNativeFrame()=when(phase.get()) {
        Phase.Waiting,is Phase.Mined -> true
        else -> false
    }
    override fun targetForNextDraw()=(phase.get() as? Phase.Mined)?.edit
    override fun wantsMossEdit()=phase.get() is Phase.Baseline
    override fun acceptNativeFrame(tick:Long,moss:Int,left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,
                                   exactNativeTarget:EidolithOwnerEditObserver.Edit?) {
        if(tick<0 || moss<0) return
        val before=phase.get()
        when(before) {
            Phase.Waiting -> if(moss==0) phase.compareAndSet(before,Phase.Baseline(tick)) else revoke()
            is Phase.Mined -> {
                val edge=before.edit
                if(exactNativeTarget!==edge) return // No old, mixed/other chunk, or fallback receipt.
                if(tick<edge.tick || moss<edge.stockAfter) return // UI may still show a previously committed frame.
                val col=edge.x.toLong()-left; val row=edge.y.toLong()-top
                if(cols<=0 || rows<=0 || cols.toLong()*rows != cells.size.toLong() ||
                   col !in 0L until cols.toLong() || row !in 0L until rows.toLong()) return
                if(moss!=edge.stockAfter || cells[(row*cols+col).toInt()]!=0) { revoke(); return }
                phase.compareAndSet(before,Phase.Checked(EidolithOwnerEditObserver.Partial(ordinal,before.baseline.tick,edge,tick)))
            }
            else -> Unit
        }
    }
    override fun acceptMossEdit(x:Int,y:Int,tick:Long,before:Int,after:Int,isAir:Boolean) {
        val start=phase.get() as? Phase.Baseline ?: return
        if(x<0 || y<0 || tick<start.tick || before!=0 || after!=1 || !isAir) { revoke(); return }
        phase.compareAndSet(start,Phase.Mined(start,EidolithOwnerEditObserver.Edit(x,y,tick,before,after)))
    }
    override fun partial():EidolithOwnerEditObserver.Partial?=(phase.get() as? Phase.Checked)?.value
    override fun revoke() { phase.getAndSet(Phase.Revoked) }

    companion object {
        fun begin(ordinal:Long,seed:Long,explicitConsent:Boolean,disposableOnly:Boolean):EidolithOwnerNativeEditReceipt? =
            if(ordinal>0 && seed==8L && explicitConsent && disposableOnly) EidolithOwnerNativeEditReceipt(ordinal) else null
    }
}
