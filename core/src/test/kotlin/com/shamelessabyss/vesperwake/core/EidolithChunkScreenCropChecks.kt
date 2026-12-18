// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.roundToInt
import kotlin.random.Random

fun main() {
    val rng=Random(0x454944)
    val out=IntArray(4)
    repeat(100_000) {
        val cols=rng.nextInt(1,129); val rows=rng.nextInt(1,129)
        val px=rng.nextInt(-8000,2000)*.25f; val py=rng.nextInt(-8000,2000)*.25f
        val unit=rng.nextInt(4,400)*.25f
        val width=rng.nextInt(1,1800); val height=rng.nextInt(1,1900)
        val x=(0 until cols).filter { (px+it*unit).roundToInt()<width && (px+(it+1)*unit).roundToInt()>0 }
        val y=(0 until rows).filter { (py+it*unit).roundToInt()<height && (py+(it+1)*unit).roundToInt()>0 }
        out.fill(-999)
        val ok=EidolithChunkScreenCrop.write(-84,81,cols,rows,px,py,unit,width,height,out)
        check(ok==(x.isNotEmpty() && y.isNotEmpty()))
        if(ok) check(out.contentEquals(intArrayOf(-84+x.first(),81+y.first(),x.size,y.size)))
        else check(out.all { it==-999 })
    }
    check(!EidolithChunkScreenCrop.write(0,0,4,4,Float.NaN,0f,10f,20,20,out))
    check(!EidolithChunkScreenCrop.write(Int.MAX_VALUE,0,2,1,0f,0f,10f,20,20,out))
    println("EIDOLITH_CHUNK_SCREEN_CROP_PASS: 100000 seeded comparisons against rounded tile edges")
}
