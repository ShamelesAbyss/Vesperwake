// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object BellvaultChecks {
    fun verify() {
        val v=IntArray(28).apply { this[7]=100 }
        fun hand(id:Int,mark:Int,y:Int=0,w:Int=0)=RootsPanel(0,v,IntArray(0),IntArray(0),
            worn=1 shl (id-1),castX=mark,castY=y,castWord=w)
        val b=LumenQuadBatch(Bellvault.LIMIT+1)
        val short=LumenQuadBatch(Bellvault.LIMIT)
        for(d in intArrayOf(-1,1)) {
            for(edge in (1401..1409)+(1501..1506)) {
                v[25]=d*edge
                check(!Bellvault.reserved(v))
                check(Bellvault.active(hand(13,d*edge))==0)
            }
            val beats=mutableSetOf<Int>()
            for(time in 20 downTo 1) {
                val mark=d*(1100+time)
                v[25]=mark
                check(Bellvault.reserved(v))
                check(Bellvault.active(hand(16,mark))==mark)
                check(Bellvault.active(hand(16,mark,1))==0)
                check(Bellvault.active(hand(16,mark,0,1))==0)
                check(Bellvault.active(hand(1,mark))==0)
                check(Bellvault.pose(mark,time-1,true)==null)
                val pose=checkNotNull(Bellvault.pose(mark,time,true))
                check(pose.maul && pose.bellvault && pose.combat)
                check(Bellvault.pose(mark,time,false)==TrailPose.BELLVAULT_2)
                beats.add(pose.vaultStep)
                for(render in listOf(true,false)) {
                    b.clear()
                    Bellvault.lift(b,pose,64f,64f,32f,d<0,render)
                    Bellvault.lift(short,pose,64f,64f,32f,d<0,render)
                    check(b.dropped==0 && b.count==if(render)18 else 10)
                    check(short.count==0 && short.dropped==0)
                    check((b.floats[0]-64)*d<0)
                }
            }
            check(beats==(0..4).toSet())
        }
        for(a in intArrayOf(Int.MIN_VALUE,-1121,-1100,0,720,1010,1100,1121,Int.MAX_VALUE)) {
            v[25]=a
            check(!Bellvault.reserved(v) && Bellvault.active(hand(16,a))==0)
            check(Bellvault.pose(a,20,true)==null)
        }
    }
}
