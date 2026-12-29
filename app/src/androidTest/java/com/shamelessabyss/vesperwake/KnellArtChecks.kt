// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object KnellArtChecks {
    fun verify() {
        val n=KnellArt.LIMIT
        check(n<=32)
        val b=LumenQuadBatch(n+2,2)
        b.artReady=false
        // No partial image, even with an existing scene or a later hold.
        b.holdForLater(1)
        check(!KnellArt.draw(b,0f,0f,32f,0,true) && b.attempted==0)
        b.clear()
        b.rect(0f,0f,1f,1f,-1)
        check(!KnellArt.draw(b,0f,0f,32f,0,false) && b.attempted==1)
        b.clear()
        for(t in intArrayOf(-1,30,Int.MIN_VALUE,Int.MAX_VALUE))
            check(!KnellArt.draw(b,0f,0f,32f,t,true))
        for(v in floatArrayOf(Float.NaN,Float.POSITIVE_INFINITY,-Float.MAX_VALUE,Float.MAX_VALUE)) {
            check(!KnellArt.draw(b,v,0f,32f,0,false))
            check(!KnellArt.draw(b,0f,v,32f,0,false))
            check(!KnellArt.draw(b,0f,0f,v,0,false))
        }
        for(v in floatArrayOf(-1f,0f,2049f))check(!KnellArt.draw(b,0f,0f,v,0,true))
        check(b.attempted==0)
        val cx=371.5f
        val cy=212f
        for(u in floatArrayOf(1f,18f,32f,53.25f,2048f)) {
            val frames=mutableSetOf<Int>()
            for(iron in listOf(false,true))for(age in 0..29) {
                b.clear()
                check(KnellArt.draw(b,cx,cy,u,age,iron) && b.count in 1..n && b.dropped==0)
                val cells=b.floats.copyOf(16*b.count)
                check(cells.all { it.isFinite() } && frames.add(cells.contentHashCode()))
                var left=cy
                var right=cy
                var opacity=0f
                for(i in 0 until b.count) {
                    val j=i*16
                    check(b.flags[i]==LumenQuadBatch.TEX_SOLID)
                    val x=cells[j]
                    val y=cells[j+1]
                    val r=cells[j+2]
                    val z=cells[j+3]
                    check(x<r && y<z && x>=cx-u*1.25f && r<=cx+u*1.25f) { "u=$u age=$age x=$x..$r" }
                    check(y>=cy-u*1.75f && z<=cy+u*.5f)
                    if(r<cx)left=minOf(left,y)
                    if(x>cx)right=minOf(right,y)
                    opacity=maxOf(opacity,cells[j+11])
                }
                if(age==14)check(left<right && right<cy-u && opacity==1f)
                if(age==29)check(opacity in .001f..0.1f)
                repeat(2) { b.rect(0f,0f,1f,1f,-1,LumenQuadBatch.FLAG_CRITICAL) }
                check(b.dropped==0 && b.criticalDrops==0)
                b.clear()
                check(KnellArt.draw(b,cx,cy,u,age,iron) && b.count*16==cells.size &&
                    b.floats.copyOf(cells.size).contentEquals(cells))
            }
            check(frames.size==60)
        }
    }
}
