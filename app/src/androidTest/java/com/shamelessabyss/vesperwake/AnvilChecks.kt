// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object AnvilChecks {
    fun verify() {
        val wild=IntArray(28).apply { this[0]=0x574c4431 }
        fun frame(r:Int,opening:Int=0,hits:Int=2,state:Int=7,hp:Int=16):LeviathanScene {
            val words=intArrayOf(0x4c455631,0,0,1,0,(r shl 16) or (opening shl 8),hits,2,
                (state shl 16) or 5,3184,90,hp)
            return checkNotNull(LeviathanScene.decode(words,words.size,wild))
        }
        val before=frame(0,50)
        fun impact(after:LeviathanScene,start:LeviathanScene=before,dx:Int=100)=
            AnvilStroke.read(19,105,23,52.5,1.2775,dx shl 16,start,after)
        val contact=frame(20,hits=3,state=9)
        val stop=checkNotNull(impact(contact))
        check(stop.stoppedFlank && stop.left==false)
        check(impact(contact,dx=-100)?.left==true)
        check(impact(contact,dx=0)==null && impact(contact,dx=101)==null)
        check(impact(frame(19,hits=3,state=9))==null)
        check(impact(frame(20,hits=3,state=9,hp=8))?.stoppedFlank==false)
        check(impact(frame(20,hits=3))?.stoppedFlank==false)
        val plain=checkNotNull(impact(contact,frame(0)))
        val miss=checkNotNull(impact(frame(20,opening=50)))
        check(!plain.stoppedFlank && !miss.stoppedFlank)
        val maul=1 shl 15
        check(!stop.current(20,105,23,contact,maul) && !stop.current(19,105,24,contact,maul))
        check(!stop.current(19,106,23,contact,maul) && !stop.current(19,105,23,contact,0))
        check(!stop.current(19,125,23,frame(0),maul))
        val seen=mutableSetOf<Int>()
        val b=LumenQuadBatch(80,12)
        val small=LumenQuadBatch(25,12)
        for(r in 20 downTo 1) {
            val f=frame(r)
            check(stop.current(19,125L-r,23,f,maul))
            for(s in listOf(plain,miss,stop)) {
                val p=AnvilStroke.stance(TrailPose.LUNGE,true,f,s)
                check(p.maul)
                seen+=p.slot
                check(AnvilStroke.stance(TrailPose.LUNGE,false,f,s)==TrailPose.LUNGE)
                check(AnvilStroke.stance(TrailPose.BRACE,true,f,s)==TrailPose.BRACE)
                for(batch in listOf(b,small)) {
                    batch.clear()
                    s.wave(batch,200f,200f,52.5,1.2775,32f,r)
                    check(batch.dropped==0 && batch.criticalDrops==0)
                    if(batch===b && r>=7 && s===stop)check(batch.count in 2..14)
                    else check(batch.count==0)
                }
            }
        }
        for(o in 90 downTo 1)
            seen+=AnvilStroke.stance(TrailPose.NORMAL,true,frame(0,o),null).slot
        check(seen==(106..115).toSet())
        val kit=RootsPanel(0,IntArray(28).apply { this[7]=100 },IntArray(0),IntArray(0),worn=maul)
        for(p in TrailPose.entries.filter { it.maul })for(left in listOf(true,false)) {
            val single=LumenQuadBatch(1,1)
            check(kit.outfit(single,16f,24f,32f,left,22,false,pose=p))
            check(single.count==1 && single.dropped==0)
            check(single.flags[0]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
            val a=single.floats
            check(a[2]-a[0]==44f && a[3]-a[1]==48f)
            check((a[4]>a[6])==left)
            val grip=a[0]+if(left)31.5f else 12.5f
            check(grip==16f+(if(left)-1 else 1)*(11.5f+p.handX))
            check(a[1]+29.5f==24.5f+p.handY)
        }
        println("ANVIL_MOTION_PASS poses=10 grips=20 wave=14 stance=90")
    }
}
