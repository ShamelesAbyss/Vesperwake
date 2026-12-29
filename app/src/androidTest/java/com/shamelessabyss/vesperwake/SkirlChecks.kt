// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object SkirlChecks {
    fun verify() {
        fun kit(word:Int,worn:Int=2)=RootsPanel(0,IntArray(28).apply { this[7]=70 },
            IntArray(0),IntArray(0),worn=worn,castX=word)
        fun scene(n:Int,flags:Int=0):LeviathanScene? {
            val wild=IntArray(28).apply { this[0]=0x574c4431 }
            val data=IntArray(8).apply { this[0]=0x4c455631; this[5]=(n shl 16) or (flags shl 24) }
            return LeviathanScene.decode(data,8,wild)
        }
        val n=Skirl.LIMIT
        val east=LumenQuadBatch(n+2,2)
        val west=LumenQuadBatch(n+2,2)
        val shot=TrailPose.LOOSE_LEVEL_1
        fun reject(b:LumenQuadBatch=east,pose:TrailPose=shot,tilt:Int=0,rest:Int=7,
                   side:Int=1,u:Float=32f) {
            Skirl.fan(b,pose,tilt,rest,side,128f,96f,u,false)
            check(b.attempted==0 && b.dropped==0)
        }
        reject(LumenQuadBatch(n-1))
        reject(LumenQuadBatch(n,1))
        east.holdForLater(1)
        reject()
        east.clear()
        east.artReady=false
        reject()
        east.artReady=true
        reject(rest=0)
        reject(rest=12)
        reject(side=0)
        reject(side= -1)
        reject(tilt=2)
        reject(u=Float.NaN)
        reject(pose=TrailPose.KNEEL)
        for(s in listOf(-1,1))for(remaining in 1..11) {
            val word=s*(1600+remaining)
            val live=checkNotNull(scene(remaining))
            for(id in listOf(2,23))check(Skirl.side(kit(word,1 shl (id-1)),live)==s)
            check(Skirl.side(kit(word,1 shl 25),live)==0)
            check(Skirl.side(kit(word),scene(remaining,128+43))==0)
            check(Skirl.side(kit(word),null)==0)
            check(Skirl.side(kit(word-s),live)==0)
            check(Skirl.side(kit(Int.MIN_VALUE),live)==0)
            check(Skirl.side(kit(1100+remaining),live)==0)
        }
        for(remaining in 1..11)for(tilt in -1..1)for(u in listOf(16f,32f,48f,64f)) {
            east.clear()
            west.clear()
            Skirl.fan(east,shot,tilt,remaining,1,128f,96f,u,false)
            Skirl.fan(west,shot,tilt,remaining,-1,128f,96f,u,true)
            check(east.count==n && west.count==n && east.dropped+west.dropped==0)
            val a=east.floats
            val b=west.floats
            for(i in 0 until n) {
                val k=i*16
                check(a[k]+b[k+2]==256f && a[k+2]+b[k]==256f)
                check(a[k+1]==b[k+1] && a[k+3]==b[k+3])
                check(a[k+2]>a[k] && a[k+3]>a[k+1])
            }
        }
    }
}
