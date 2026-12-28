// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object SlipwakeChecks {
    fun verify() {
        val wild=IntArray(28).also { it[0]=0x574c4431 }
        val health=IntArray(28).also { it[7]=100 }
        fun panel(witness:Int=0,shield:Int=0)=
            RootsPanel(0,health,IntArray(0),IntArray(0),worn=1,castX=witness,guarding=shield)
        fun field(direction:Int,clock:Int,rest:Int=0)=LeviathanScene.decode(intArrayOf(
            0x4c455631,0,0,0,0,(direction shl 30) or (clock shl 24) or (rest shl 16),0,0),8,wild)
        val rider=panel()
        val open=LumenQuadBatch(12)
        val packed=LumenQuadBatch(24,17)
        val water=checkNotNull(Fordlight.read(intArrayOf(0x464f5231,0,0,800,0,0,1,0,0,0,0,0,1)
            .copyOf(28)))
        for(direction in 0..3)for(clock in 0..63) {
            val f=field(direction,clock)
            val base=TrailPose.choose(rider,true,false,true,0,true,f,wild)
            val pose=Slipwake.travel(base,rider,f,true)
            if(direction !in 1..2 || clock !in 38..48) {
                check(!pose.slip)
                continue
            }
            check(pose.slipStep==48-clock && f!=null && f.evading==(clock>=42))
            check(Slipwake.travel(base,rider,f,false)==base)
            check(Slipwake.travel(base,panel(shield=1),f,true)==base)
            check(Slipwake.travel(TrailPose.NORMAL,rider,f,true)==TrailPose.NORMAL)
            open.clear()
            Slipwake.dust(open,pose,f,64f,64f,32f,false)
            check(open.count==when(clock){48->6;38->0;else->8} && open.dropped==0)
            Slipwake.dust(packed,pose,f,64f,64f,32f,false)
            check(packed.attempted==0)
            open.clear()
            water.wake(open,pose,64f,64f,64f,64f,.5,.28,32f,direction==1,0L)
            check(open.count in 1..10 && open.dropped==0)
            for(i in 0 until open.count) {
                check(open.floats[16*i]>=48f && open.floats[16*i+2]<=80f)
            }
        }
        for(d in 1..2)for(rest in 1..10) {
            val f=field(if(rest>6)d else 0,31+rest,rest)
            val base=TrailPose.choose(rider,true,false,false,13,true,f,wild)
            val sign=if(d==1)-1 else 1
            val word=sign*(800+rest)
            val hit=Slipwake.thrust(base,panel(word),f,true)
            check(hit.spear && hit!=base)
            for(stale in intArrayOf(0,sign*rest,word+sign,word-sign,Int.MIN_VALUE))
                check(Slipwake.thrust(base,panel(stale),f,true)==base)
            check(Slipwake.thrust(base,panel(word),f,false)==base)
            check(Slipwake.thrust(base,panel(word,1),f,true)==base)
            open.clear()
            Slipwake.flash(open,hit,f,64f,64f,32f,d==1)
            check(open.count==if(rest>=5)10 else 0)
        }
    }
}
