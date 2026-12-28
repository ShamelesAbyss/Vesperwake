// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object NeedleChecks {
    private fun shield(body:List<TrailPose>) {
        val b=LumenQuadBatch(2,2).apply { artReady=true }
        for(guard in 0..24) {
            val kit=RootsPanel(0,IntArray(28).apply { this[7]=70 },IntArray(0),IntArray(0),
                worn=(1 shl 27) or (1 shl 5),guarding=guard)
            for(p in body) for(left in listOf(false,true)) {
                b.clear()
                check(kit.outfit(b,16f,24f,32f,left,0,false,pose=p))
                check(b.count==2 && b.dropped==0)
                val f=b.floats
                val l=if(left)32f-f[2] else f[0]
                val r=if(left)32f-f[0] else f[2]
                if(guard==0) {
                    check(r<=15+p.headX && f[1]==13f+p.chest)
                } else {
                    check(l>=26+p.headX && l<=27.5f+p.handX)
                }
                check(f[3]<=46f && f[19]<=46f)
            }
        }
    }

    fun verify() {
        val body=TrailPose.entries.filter { it.spellStep in 6..11 }
        check(body.map { it.slot }==(122..127).toList())
        shield(body)
        val east=LumenQuadBatch(24,8)
        val west=LumenQuadBatch(16,0)
        val small=LumenQuadBatch(24,8)
        for(p in TrailPose.entries) if(p.spellStep !in 6..11)
            NeedleArt.draw(east,p,64f,80f,32f,false)
        for(u in listOf(0f,-1f,Float.NaN,Float.POSITIVE_INFINITY))
            NeedleArt.draw(east,body.first(),64f,80f,u,false)
        NeedleArt.draw(east,body.first(),Float.NaN,80f,32f,false)
        NeedleArt.draw(east,body.first(),64f,Float.NEGATIVE_INFINITY,32f,false)
        check(east.attempted==0)

        // Independently sampled from the six dressed, right-facing cels.
        val gemX=floatArrayOf(33.5f,32.5f,28.5f,21.5f,17.5f,13.5f)
        val gemY=floatArrayOf(-17.5f,-21.5f,-23.5f,-26.5f,-26.5f,-26.5f)
        for(foundry in listOf(true,false)) for(u in listOf(9f,17.25f,32f,44.125f,72f)) {
            val marks=mutableSetOf<Int>()
            east.artReady=foundry
            west.artReady=foundry
            for((i,p) in body.withIndex()) {
                east.clear()
                west.clear()
                NeedleArt.draw(east,p,64f,80f,u,false)
                NeedleArt.draw(west,p,64f,80f,u,true)
                val n=east.count
                check(n in 1..16 && west.count==n && east.dropped==0 && west.dropped==0)
                check(marks.add(east.floats.copyOf(16*n).contentHashCode()))
                val q=u/32f
                val cx=64f+q*(if(foundry)gemX[i] else 12.5f+p.handX)
                val cy=80f+q*(if(foundry)gemY[i] else -24.5f+p.handY)
                var lit=false
                for(j in 0 until n) {
                    check(east.flags[j]==0 && west.flags[j]==0)
                    val k=j*16
                    val f=east.floats
                    val g=west.floats
                    check(f[k]<f[k+2] && f[k+1]<f[k+3])
                    check(f[k]+g[k+2]==128f && f[k+2]+g[k]==128f)
                    check(f[k+1]==g[k+1] && f[k+3]==g[k+3])
                    for(c in 4..15)check(f[k+c]==g[k+c])
                    check(f[k+11]>0f && f[k+11]<=1f)
                    check(f[k]>=cx-10*q && f[k+2]<=cx+22*q)
                    check(f[k+1]>=cy-11*q && f[k+3]<=cy+11*q)
                    if(cx in f[k]..f[k+2] && cy in f[k+1]..f[k+3])lit=true
                }
                check(lit)
                // The maximum is optional. Even one missing slot must
                // suppress the entire motif without touching the HUD.
                small.clear()
                small.artReady=foundry
                small.holdForLater(17-n)
                NeedleArt.draw(small,p,64f,80f,u,false)
                check(small.attempted==0 && small.count==0)
                small.holdForLater(16-n)
                NeedleArt.draw(small,p,64f,80f,u,false)
                check(small.count==n && small.dropped==0)
            }
        }
        println("NEEDLE_ART_PASS 6 cels, 2 staff paths, 5 scales, mirrored jewel, 16 optional quads")
    }
}
