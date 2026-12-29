// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object RainpinChecks {
    fun verify() {
        fun kit(word:Int,worn:Int=1 shl 25)=RootsPanel(0,IntArray(28).apply { this[7]=70 },
            IntArray(0),IntArray(0),worn=worn,castX=word)
        fun scene(n:Int,flags:Int=0):LeviathanScene? {
            val wild=IntArray(28).apply { this[0]=0x574c4431 }
            val data=IntArray(8).apply { this[0]=0x4c455631; this[5]=(n shl 16) or (flags shl 24) }
            return LeviathanScene.decode(data,8,wild)
        }
        val n=RainpinArt.LIMIT
        val east=LumenQuadBatch(n+2,2)
        val west=LumenQuadBatch(n+2,2)
        val tight=LumenQuadBatch(n+1,2)
        for(s in listOf(-1,1))for(r in 1..18) {
            val word=s*(1800+r)
            val live=checkNotNull(scene(r))
            check(Rainpin.side(kit(word),live)==s)
            check(Rainpin.side(kit(word,2),live)==0)
            check(Rainpin.side(kit(word),scene(r,128+43))==0)
            check(Rainpin.side(kit(word),null)==0)
            for(bad in intArrayOf(word-s,Int.MIN_VALUE,1600+r,1700+r,1100+r))
                check(Rainpin.side(kit(bad),live)==0)
        }
        for(tilt in 0..1)for(u in listOf(16f,32f,48f,64f))for(still in listOf(false,true)) {
            val p=if(tilt==0)TrailPose.LOOSE_LEVEL_1 else TrailPose.LOOSE_LOW_1
            var frozen:FloatArray?=null
            for(r in 1..18) {
                east.clear()
                west.clear()
                check(!RainpinArt.draw(tight,p,tilt,r,1,128f,96f,u,false,still))
                check(!RainpinArt.draw(east,p,tilt,r,-1,128f,96f,u,false,still))
                check(RainpinArt.draw(east,p,tilt,r,1,128f,96f,u,false,still))
                check(RainpinArt.draw(west,p,tilt,r,-1,128f,96f,u,true,still))
                check(east.count==(if(still)20 else 64) && west.count==east.count)
                check(east.dropped+west.dropped+tight.dropped+tight.count==0)
                val a=east.floats
                val b=west.floats
                if(still) {
                    if(frozen==null)frozen=a.copyOf() else check(frozen.contentEquals(a))
                }
                for(j in 0 until east.count) {
                    val q=j*16
                    check(a[q]+b[q+2]==256f && a[q+2]+b[q]==256f)
                    check(a[q+1]==b[q+1] && a[q+3]==b[q+3])
                    check(a[q+2]>a[q] && a[q+3]>a[q+1])
                }
            }
        }
    }
}
