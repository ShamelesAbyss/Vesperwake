// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object SnareChecks {
    fun verify() {
        val wild=IntArray(28).also { it[0]=0x574c4431 }
        val hp=IntArray(28).also { it[7]=100 }
        fun kit(word:Int,hand:Int=15,guard:Int=0,spell:Int=0)=
            RootsPanel(0,hp,IntArray(0),IntArray(0),worn=1 shl (hand-1),
                castX=word,guarding=guard,castWord=spell)
        fun pair(recovery:Int,extra:Int=0,life:Int=24):LeviathanScene {
            val words=intArrayOf(0x4c455631,0,0,2,0,(recovery shl 16) or extra,0,0,
                458779,3589,90,life,458779,3131,90,life)
            return checkNotNull(LeviathanScene.decode(words,words.size,wild))
        }
        val line=LumenQuadBatch(24,3)
        val short=LumenQuadBatch(24,4)
        for(slot in 0..1)for(rest in 1..15) {
            val d=if(slot==0)1 else -1
            val f=pair(rest)
            val w=d*(900+slot*32+rest)
            val who=checkNotNull(Snare.caught(kit(w),f,true))
            check(who.slot==slot && who.hp==24)
            val base=if(rest>3)TrailPose.LUNGE else TrailPose.COIL
            val pose=Snare.stance(base,who,rest)
            check(pose.snare && pose.snareStep==(15-rest)/3)
            check(Snare.stance(TrailPose.NORMAL,who,rest)==pose)
            check(Snare.stance(TrailPose.BRACE,who,rest)==TrailPose.BRACE)
            check(Snare.stance(base,null,rest)==base)
            fun draw(b:LumenQuadBatch,left:Boolean) {
                b.clear()
                Snare.line(b,pose,who,rest,left,500f,300f,500f,300f,52.5,1.28,32f)
                check(b.dropped==0 && b.criticalDrops==0)
            }
            draw(short,d<0)
            check(short.count==0)
            draw(line,d>0)
            check(line.count==0)
            draw(line,d<0)
            if(rest<=3)check(line.count==0) else {
                check(line.count==if(rest>10)21 else 18)
                fun centre(i:Int)=(line.floats[i*16]+line.floats[i*16+2])*.5f
                check(centre(0)==500f+d*SnareArt.tipX(pose))
                check(centre(16)==500f+(who.x-52.5).toFloat()*32f)
            }
            check(Snare.caught(kit(w),f,false)==null)
            check(Snare.caught(kit(w,guard=2),f,true)==null)
            check(Snare.caught(kit(w,spell=1),f,true)==null)
            check(Snare.caught(kit(w,1),f,true)==null)
            check(Snare.caught(kit(w),pair(rest,life=0),true)==null)
            check(Snare.caught(kit(w),pair(rest,1 shl 8),true)==null)
            for(miss in intArrayOf(0,w+d,w-d,d*810,Int.MIN_VALUE,Int.MAX_VALUE))
                check(Snare.caught(kit(miss),f,true)==null)
        }
    }
}
