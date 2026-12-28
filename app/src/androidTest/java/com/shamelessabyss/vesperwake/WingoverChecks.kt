// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object WingoverChecks {
    fun verify() {
        val wild=IntArray(28).also { it[0]=0x574c4431 }
        val hp=IntArray(28).also { it[7]=100 }
        fun kit(word:Int,hand:Int=15,guard:Int=0,spell:Int=0)=
            RootsPanel(0,hp,IntArray(0),IntArray(0),worn=1 shl (hand-1),
                castX=word,guarding=guard,castWord=spell)
        fun pair(rest:Int,life:Int=22):LeviathanScene {
            val p=intArrayOf(0x4c455631,0,0,2,0,rest shl 16,0,0,
                458779,3589,90,life,458779,3131,90,life)
            return checkNotNull(LeviathanScene.decode(p,p.size,wild))
        }
        val frame=IntArray(28)
        frame[0]=0x4e4a5231
        frame[4]=1
        frame[6]=1
        val fold=checkNotNull(Nightjar.read(frame))
        frame[1]=1
        frame[6]=2
        val glide=checkNotNull(Nightjar.read(frame))
        val arm=LumenQuadBatch(64)
        val room=LumenQuadBatch(WingoverLine.LIMIT)
        val short=LumenQuadBatch(WingoverLine.LIMIT,1)
        val cuts=mutableSetOf<TrailPose>()
        check(Wingover.pose(0)==TrailPose.NORMAL && Wingover.pose(16)==TrailPose.NORMAL)
        for(slot in 0..1)for(d in -1..1 step 2)for(rest in 1..15) {
            val field=pair(rest)
            val w=d*(1200+slot*32+rest)
            val ready=kit(w)
            val member=checkNotNull(Wingover.caught(ready,field,glide,true))
            check(member.slot==slot && member.hp==22 && Snare.caught(ready,field,true)==null)
            check(Wingover.caught(ready,field,glide,false)==null)
            check(Wingover.caught(ready,field,fold,true)==null)
            check(Wingover.caught(ready,field,null,true)==null)
            check(Wingover.caught(ready,pair(rest,0),glide,true)==null)
            check(Wingover.caught(kit(w,16),field,glide,true)==null)
            check(Wingover.caught(kit(w,guard=1),field,glide,true)==null)
            check(Wingover.caught(kit(w,spell=1),field,glide,true)==null)
            for(miss in intArrayOf(0,w+d,w-d,d*(900+slot*32+rest),Int.MIN_VALUE,Int.MAX_VALUE))
                check(Wingover.caught(kit(miss),field,glide,true)==null)

            val pose=Wingover.pose(rest)
            check(pose.airborne && WingoverArt.fits(pose))
            cuts.add(pose)
            val left=d<0
            arm.clear()
            check(ready.outfit(arm,500f,300f,32f,left,0,false,wild,true,pose,rest,wing=true))
            check(arm.count in 2..64 && arm.dropped==0 && arm.criticalDrops==0)
            fun line(b:LumenQuadBatch) {
                b.clear()
                WingoverLine.draw(b,pose,member,rest,left,500f,300f,500f,300f,52.5,-1.0,32f)
                check(b.dropped==0 && b.criticalDrops==0)
            }
            line(short)
            check(short.count==0)
            room.artReady=false
            line(room)
            check(room.count==0)
            room.artReady=true
            line(room)
            check(room.count==WingoverLine.LIMIT)
            fun mid(i:Int)=(room.floats[16*i]+room.floats[16*i+2])*.5f
            check(mid(0)==500f+d*(WingoverArt.tipX(pose)+.5f))
            check(mid(18)==500f+(member.x-52.5).toFloat()*32f)
        }
        check(cuts.size==5)
    }
}
