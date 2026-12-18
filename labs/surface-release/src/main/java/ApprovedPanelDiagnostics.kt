// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/** Exact arithmetic only: no coordinates, dimensions, pixel values or identifiers escape. */
internal class ApprovedPanelDiagnostics {
    private var n=0
    private var ever=0
    private var always=REQUIRED
    private var last=0
    private var hints=0
    fun note(requiredGood:Int, optionalHints:Int) {
        require(requiredGood and REQUIRED==requiredGood && optionalHints and OPTIONAL==optionalHints)
        val invalid=requiredGood xor REQUIRED
        n++
        ever=ever or invalid
        always=always and invalid
        last=invalid
        hints=hints or optionalHints
    }
    fun receipt():String {
        if(n==0) return "samples=NONE alpha=NOT_TESTED pixels=NOT_TESTED"
        fun hex(v:Int)=v.toString(16).padStart(4,'0')
        return "samples=POLL ever=${hex(ever)} always=${hex(always)} last=${hex(last)} hints=${hex(hints)} alpha=NOT_TESTED pixels=NOT_TESTED"
    }
    companion object {
        // Bits 0..13 must all be true. Sideband hints can never admit a frame.
        const val REQUIRED=0x3fff
        const val OPTIONAL=0x000f
        fun mask(vararg flags:Boolean):Int=flags.foldIndexed(0){i,v,on -> if(on)v or (1 shl i) else v}
    }
}
