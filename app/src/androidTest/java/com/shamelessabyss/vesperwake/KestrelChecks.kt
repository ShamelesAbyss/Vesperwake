// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object KestrelChecks {
    fun verify() {
        val s=IntArray(28)
        s[0]=0x4e4a5231
        s[1]=1
        s[4]=1
        s[6]=2
        s[9]=1
        fun view()=checkNotNull(Nightjar.read(s))
        val sail=TrailPose.SAIL_2
        val edge=view()
        check(Kestrel.layer(sail,edge,true)==sail)
        s[10]=1
        check(Kestrel.layer(sail,null,true)==sail)
        val actual=view()
        for(p in TrailPose.entries) {
            check(Kestrel.layer(p,actual,false)==p)
            check(Kestrel.layer(p,actual,true)==if(p.slot in 42..45)TrailPose.KESTREL_0 else p)
        }
        val room=LumenQuadBatch(Kestrel.LIMIT+1)
        val held=LumenQuadBatch(Kestrel.LIMIT+1,1)
        for(d in intArrayOf(1,-1))for(built in 0..1) {
            s[9]=d
            s[20]=built
            for(t in 0..239) {
                s[5]=t
                val bird=view()
                val body=Kestrel.layer(sail,bird,true)
                check(body.airborne && body.alive && body.liftStep==t/5%4 && bird.liftSide==d)
                for(left in listOf(true,false)) {
                    room.clear()
                    Kestrel.seeds(room,body,bird,64f,64f,32f,left)
                    check(room.count==Kestrel.LIMIT && room.dropped==0)
                    for(j in 0 until room.count*16 step 16) {
                        val a=room.floats
                        check(a[j]<a[j+2] && a[j+1]<a[j+3])
                        for(i in j..j+3)check(a[i] in 16f..112f)
                    }
                }
            }
        }
        val wing=Kestrel.layer(sail,actual,true)
        Kestrel.seeds(held,wing,actual,64f,64f,32f,true)
        Kestrel.seeds(held,wing,edge,64f,64f,32f,true)
        check(held.attempted==0 && held.dropped==0)
        s[10]=0
        check(Kestrel.layer(sail,view(),true)==sail)
    }
}
