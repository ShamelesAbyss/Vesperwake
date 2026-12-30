// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.roundToInt

internal object FungalClearingChecks {
    fun verify() {
        val a=MycelithSheet
        val b=LumenQuadBatch(7)
        val small=LumenQuadBatch(6)
        val raw=IntArray(28)
        val used=BooleanArray(34)
        for(side in intArrayOf(-1,1))for(state in intArrayOf(0,1,0x4c4f4f4d)) {
            intArrayOf(0x56454c31,-19,44,side,-19+5*side,34,36,-19-side,43,1,15,239,state).copyInto(raw,15)
            val room=checkNotNull(Velvetdeep.read(raw))
            fun emit(batch:LumenQuadBatch,tick:Long,near:Boolean,motion:Boolean=true):Int {
                batch.clear()
                return FungalClearing.draw(batch,room,520f,340f,-18.0,42.0,48f,tick,
                    -18.5+(if(near)3.42*side else 0.0),43.28,motion)
            }
            check(emit(small,0,false)<0 && small.count==0 && small.dropped==0)
            b.artReady=false
            check(emit(b,0,false)<0 && b.count==0)
            b.artReady=true
            check(emit(b,0,false,false)>=0)
            val still=b.floats.copyOf()
            check(emit(b,101,false,false)>=0 && still.contentEquals(b.floats))
            for(near in booleanArrayOf(false,true)) {
                var support= -1
                var footX=0f
                for(tick in 0..479) {
                    val i=emit(b,tick.toLong(),near)
                    used[i]=true
                    check(b.count==(if(state==0)5 else 6) && b.dropped==0 && b.canFitScene(1))
                    check(b.flags[4]==LumenQuadBatch.TEX_SURVEYOR && b.flags[3]==LumenQuadBatch.TEX_SCENE)
                    val q=b.floats
                    val m=4*16
                    val d=if(q[m+4]<q[m+6])1 else -1
                    val px=48f/30f
                    val pivot=if(d>0)q[m]+px*a.pivotX(i) else q[m+2]-px*a.pivotX(i)
                    check((minOf(q[m+4],q[m+6])*1956).roundToInt()==a.x(i))
                    check((q[m+5]*572).roundToInt()==a.y(i)+520)
                    check((q[m+7]*572).roundToInt()==a.y(i)+520+a.h(i))
                    check(abs(q[m+1]+px*a.pivotY(i)-436f)<.001f)
                    check(side*(pivot-496f)/48f in 2.249f..3.421f)
                    val capX=pivot+d*px*(a.anchorX(i,a.CAP)-a.pivotX(i))
                    check(abs((q[m-16]+q[m-14])/2-capX)<.001f)
                    if(state!=0)check(q[m+20]==(if(state==1)1160f else 1196f)/512f)
                    val planted=a.planted(i)
                    if(planted>=0) {
                        val contact=pivot+d*px*(a.anchorX(i,planted)-a.pivotX(i))
                        if(support==planted)check(abs(contact-footX)<.04f)
                        footX=contact
                    }
                    support=planted
                }
            }
        }
        check(used.all { it })
    }
}
