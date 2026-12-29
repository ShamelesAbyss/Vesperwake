// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object RepriseChecks {
    fun verify() {
        val n=RepriseGlint.LIMIT
        check(n<=36)
        val east=LumenQuadBatch(n+2,2)
        val west=LumenQuadBatch(n+2,2)
        val contact=TrailPose.CROSS_1
        fun deny(b:LumenQuadBatch=east,p:TrailPose=contact,word:Int=1303,
                 x:Float=128f,y:Float=96f,u:Float=32f,left:Boolean=false) {
            RepriseGlint.draw(b,p,word,x,y,u,left)
            check(b.attempted==0 && b.dropped==0)
        }
        deny(LumenQuadBatch(n-1))
        deny(LumenQuadBatch(n,1))
        east.holdForLater(1)
        deny()
        east.clear()
        east.artReady=false
        deny()
        east.artReady=true
        deny(x=Float.MAX_VALUE)
        deny(y=Float.POSITIVE_INFINITY)
        deny(x=Float.NaN)
        deny(u=Float.NaN)
        deny(u=0f)
        deny(u=2049f)
        for(p in TrailPose.entries)for(left in listOf(false,true)) {
            val dir=if(left)-1 else 1
            val valid=when(p) {
                TrailPose.CROSS_1 -> 1303*dir
                TrailPose.CROSS_3 -> 1302*dir
                TrailPose.CROSS_5 -> 1301*dir
                else -> null
            }
            for(word in intArrayOf(Int.MIN_VALUE,-1304,-1303,-1302,-1301,-1300,-405,-305,0,
                305,405,1300,1301,1302,1303,1304,Int.MAX_VALUE)) {
                if(word!=valid)deny(p=p,word=word,left=left)
            }
        }
        val seen=mutableSetOf<Int>()
        for(i in 0..2)for(scale in listOf(.5f,1f,1.5f,2f)) {
            val p=TrailPose.entries[TrailPose.CROSS_1.ordinal+2*i]
            val word=1303-i
            east.clear()
            west.clear()
            RepriseGlint.draw(east,p,word,128f,96f,32*scale,false)
            RepriseGlint.draw(west,p,-word,128f,96f,32*scale,true)
            check(east.count==n && west.count==n && east.dropped+west.dropped==0)
            val a=east.floats
            val b=west.floats
            val tip=128f+scale*(CrosscutArt.tipX(p,i==1)+.5f)
            val y=96f+scale*(CrosscutArt.tipY(p,i==1)+.5f)
            var line=false
            for(k in 0 until n) {
                val j=16*k
                check(east.flags[k]==LumenQuadBatch.TEX_SOLID && west.flags[k]==east.flags[k])
                check(a[j]+b[j+2]==256f && a[j+2]+b[j]==256f)
                for(v in 1..15)if(v!=2)check(a[j+v]==b[j+v])
                check(a[j]<a[j+2] && a[j+1]<a[j+3])
                check(a[j]>=128f+scale*16 && a[j+2]<=128f+scale*64)
                check(a[j+1]>=96f-28*scale && a[j+3]<=96f+20*scale)
                if(a[j]<tip && tip<a[j+2] && a[j+1]<y && y<a[j+3] &&
                    a[j+2]-a[j]>=16*scale && a[j+3]-a[j+1]==scale)line=true
            }
            check(line && seen.add(a.contentHashCode()))
            repeat(2) { east.rect(0f,0f,1f,1f,-1,LumenQuadBatch.FLAG_CRITICAL) }
            check(east.dropped==0 && east.criticalDrops==0)
        }
    }
}
