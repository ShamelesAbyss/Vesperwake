// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Interpret the same immutable Market quote used to accept the catch.
 * No client clock, inventory prediction or saved line. */
internal object GlassfinCatch {
    private const val PAN=1 shl 29
    private const val SCALE=1 shl 30
    private const val BANK=PAN or 256 or 2048
    private const val SEA=(31 shl 17) or (7 shl 26)
    private fun bank(p:IntArray)=p.size==28 && p[0]==RootsPanel.QUERY &&
        p[7] in 1..100 && p[27]>=0 && p[27] and (BANK or SEA)==BANK

    fun offered(p:IntArray)=bank(p) && p[27] and (SCALE or 0x1f600)==0 && (3..6).any { p[it]==169 }

    fun active(p:IntArray):Boolean {
        if(!bank(p))return false
        val f=p[27]
        val dx=(f ushr 12 and 7)-2
        return f and 512!=0 && f and (3 shl 15)==0 && (dx==1 || dx== -1) &&
            (f and SCALE==0 || (f and 1024!=0 && (3..6).any { p[it]==170 }))
    }

    fun ready(p:IntArray)=active(p) && p[27] and SCALE!=0
    fun receipt(p:IntArray):String?=when {
        ready(p) -> "Glassfin   /   +1 Lumen   +1 flint"
        p.size!=28 || p[0]!=RootsPanel.QUERY || p[7] !in 1..100 ||
            p[27] and SCALE!=0 || (3..6).none { p[it]==170 } -> null
        else -> "Reeled in   /   +1 Lumen"
    }
}
