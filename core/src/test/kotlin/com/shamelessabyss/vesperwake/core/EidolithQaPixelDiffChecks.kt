// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    val expected=intArrayOf(0xff110033.toInt(),0xff220044.toInt(),0xff995517.toInt(),0xff667788.toInt())
    val flip=intArrayOf(expected[2],expected[3],expected[0],expected[1])
    val expectedMatch=EidolithQaPixelDiff.summarize(expected,expected,2,2)!!
    check(expectedMatch.exact==4 && expectedMatch.verticalFlipExact==0 && expectedMatch.maxRgbDelta==0)
    val flipped=EidolithQaPixelDiff.summarize(expected,flip,2,2)!!
    check(flipped.exact==0 && flipped.verticalFlipExact==4)
    val swapped=expected.map { (it and 0xff00ff00.toInt()) or ((it and 255) shl 16) or ((it ushr 16) and 255) }.toIntArray()
    val swap=EidolithQaPixelDiff.summarize(expected,swapped,2,2)!!
    check(swap.exact==0 && swap.redBlueSwapExact==4)
    val black=EidolithQaPixelDiff.summarize(expected,IntArray(4),2,2)!!
    check(black.exact==0 && black.blackRgb==4 && black.alphaNotOpaque==4 && black.maxRgbDelta==153)
    check(EidolithQaPixelDiff.summarize(expected,IntArray(1),2,2)==null)
    check(EidolithQaPixelDiff.summarize(expected,expected,Int.MAX_VALUE,2)==null)
    println("EIDOLITH_QA_CONSUMER_DIFF_PASS")
}
