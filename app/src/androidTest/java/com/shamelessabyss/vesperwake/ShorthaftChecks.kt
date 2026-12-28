// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object ShorthaftChecks {
    fun verify() {
        val wild=IntArray(28).apply { this[0]=0x574c4431 }
        fun clock(n:Int)=checkNotNull(LeviathanScene.decode(
            intArrayOf(0x4c455631,0,0,0,0,n shl 16,1,0),8,wild))
        fun kit(side:Int,y:Int=0,shot:Int=0,guard:Int=0)=RootsPanel(0,
            IntArray(28).apply { this[7]=98 },IntArray(0),IntArray(0),
            worn=33,guarding=guard,castX=side,castY=y,castWord=shot)
        val sequence=listOf(5,4,4,3,3,2,2,1,1,0)
        val east=LumenQuadBatch(22,12)
        val west=LumenQuadBatch(22,12)
        for(i in 1..10) {
            val frame=clock(i)
            for(d in listOf(1,-1)) {
                val a=kit(d*i)
                fun pose(p:RootsPanel=a,b:TrailPose=TrailPose.NORMAL,armed:Boolean=true,
                         grounded:Boolean=true,animate:Boolean=true)=Shorthaft.stance(b,armed,grounded,animate,frame,p)
                val q=pose()
                check(q.shortStep==sequence[i-1] && pose(b=TrailPose.LUNGE)==q && pose(b=TrailPose.COIL)==q)
                for(b in TrailPose.entries)if(b!=TrailPose.LUNGE && b!=TrailPose.COIL && b!=TrailPose.NORMAL)
                    check(pose(b=b)==b)
                for(p in listOf(kit(0),kit(i+1),kit(i,y=1),kit(i,shot=3),kit(i,guard=7),kit(Int.MIN_VALUE)))
                    check(pose(p)==TrailPose.NORMAL)
                check(!pose(armed=false).shorthaft && !pose(grounded=false).shorthaft && !pose(animate=false).shorthaft)
            }
        }
        for(p in TrailPose.entries)for(u in listOf(8f,19f,32f,46.5f,72f)) {
            east.clear()
            west.clear()
            Shorthaft.sparks(east,p,128f,100f,u,false)
            Shorthaft.sparks(west,p,128f,100f,u,true)
            val n=when(p.shortStep){0->10;1,2->8;else->0}
            check(east.count==n && west.count==n && east.dropped+west.dropped==0)
            for(j in 0 until n) {
                val at=16*j
                check(east.floats[at]+west.floats[at+2]==256f && east.floats[at+2]+west.floats[at]==256f)
                check(east.floats[at+1]==west.floats[at+1])
            }
            if(n>0) {
                east.clear()
                east.holdForLater(11-n)
                Shorthaft.sparks(east,p,128f,100f,u,false)
                check(east.attempted==0)
            }
        }
        println("SHORTHAFT_ART_PASS poses=6 mirrored=5 reserve=10")
    }
}
