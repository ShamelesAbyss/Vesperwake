// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Aggregate diagnostics only. A transformed candidate is never accepted. */
object EidolithQaPixelDiff {
    data class Summary(
        val pixels: Int,
        val exact: Int,
        val alphaNotOpaque: Int,
        val blackRgb: Int,
        val verticalFlipExact: Int,
        val redBlueSwapExact: Int,
        val maxRgbDelta: Int,
    )
    fun summarize(expected: IntArray, actual: IntArray, w: Int, h: Int): Summary? {
        if(w !in 1..192 || h !in 1..128 || expected.size!=w*h || actual.size!=expected.size)return null
        var exact=0;var badAlpha=0;var black=0;var flip=0;var swapped=0;var maxDelta=0
        for(i in actual.indices) {
            val a=actual[i]; val e=expected[i]
            if(a==e)exact++
            if(a ushr 24!=255)badAlpha++
            if((a and 0xffffff)==0)black++
            if(a==expected[(h-1-i/w)*w+i%w])flip++
            val swap=(e and 0xff00ff00.toInt()) or ((e and 255) shl 16) or ((e ushr 16) and 255)
            if(a==swap)swapped++
            for(shift in 0..16 step 8) {
                val d=kotlin.math.abs(((a ushr shift) and 255)-((e ushr shift) and 255))
                if(d>maxDelta)maxDelta=d
            }
        }
        return Summary(actual.size,exact,badAlpha,black,flip,swapped,maxDelta)
    }
}
