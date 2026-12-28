// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object EchohoverChecks {
    fun verify() {
        val p=IntArray(28)
        intArrayOf(0x45434831,42,13,1,40,12,17,1,44,10,0,120,1).copyInto(p,15)
        fun view()=checkNotNull(Echohover.read(p))
        check(Echohover.read(p.copyOf(27))==null && Echohover.read(p.copyOf(29))==null)
        for(i in 15..27)for(v in intArrayOf(Int.MIN_VALUE,Int.MAX_VALUE)) {
            check(Echohover.read(p.copyOf().also { it[i]=v })==null)
        }
        val room=LumenQuadBatch(Echohover.LIMIT)
        val full=LumenQuadBatch(Echohover.LIMIT-1)
        fun paint(b:LumenQuadBatch,motion:Boolean=true,x:Double=42.5)=
            view().draw(b,512f,384f,x,13.0,32f,motion)
        check(!paint(full) && full.count==0 && full.dropped==0)
        room.artReady=false
        check(!paint(room))
        room.artReady=true
        check(!paint(room,x=100.0) && !paint(room,x=Double.NaN) && room.count==0)
        val start=view()
        check(!start.callsAfter(null) && !start.callsAfter(start))
        p[26]=105
        check(!start.callsAfter(view()))
        p[26]=118
        check(start.callsAfter(view()))
        p[19]=39
        check(!start.callsAfter(view()))
        for(d in intArrayOf(1,-1))for(span in 2..4)for(height in intArrayOf(3,10)) {
            p[18]=d
            p[19]=42-d*span
            p[22]=d
            p[23]=42+2*d
            p[24]=13-height
            val poses=mutableSetOf<Pair<Float,Float>>()
            var calls=0
            var last:Echohover?=null
            var still:FloatArray?=null
            for(tick in 0..239) {
                p[26]=tick
                val current=view()
                if(current.callsAfter(last))calls++
                last=current
                room.clear()
                check(paint(room) && room.count in 1..Echohover.LIMIT && room.dropped==0)
                val f=room.floats
                poses.add(minOf(f[4],f[6]) to f[5])
                check(f[1]>=384f-32*height-.01f && f[3]<384f)
                val a=512-32*d*(span-1)
                check(f[0]>=minOf(a,512)-16.01f && f[2]<=maxOf(a,512)+16.01f)
                if(tick==120)check(room.count==Echohover.LIMIT)
                room.clear()
                check(paint(room,false) && room.count==Echohover.LIMIT)
                if(still==null)still=f.copyOf() else check(still.contentEquals(f))
            }
            check(poses.size==16 && calls==1)
        }
        p[27]=0
        check(!view().ready && start.ready && view().hint!=start.hint)
    }
}
