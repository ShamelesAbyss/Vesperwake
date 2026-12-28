// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object ChorusglassChecks {
    fun verify() {
        // Tiny 142, as measured after both lights have been paid for.
        val p=IntArray(28)
        intArrayOf(0x43485231,220,52,0x3444444,0x333,0xaa955,787,60,192,3,3,3,0).copyInto(p,15)
        fun view()=checkNotNull(Chorusglass.read(p))
        val ready=view()
        fun reject(i:Int,v:Int)=check(Chorusglass.read(p.copyOf().also { it[i]=v })==null)
        for(i in 15..27)for(v in intArrayOf(Int.MIN_VALUE,Int.MAX_VALUE))reject(i,v)
        for(n in intArrayOf(0,15,27,29))check(Chorusglass.read(p.copyOf(n))==null)
        reject(0,0x53554e31)
        p[0]=0x53554e31
        p[1]=219
        p[2]=52
        p[7]=3
        check(view().x==ready.x)
        reject(3,1)
        reject(4,1)
        reject(7,4)
        reject(0,0x43484e31)
        p.fill(0,0,15)
        reject(18,p[18] and 0xf0fffff)
        reject(20,p[20] and 3.inv())
        reject(21,0)
        reject(22,1024)
        reject(23,64)
        reject(24,2)
        reject(25,1)
        reject(26,240)
        for(i in -1..13) {
            check(ready.roof(i)==when(i) { in 0..5->39;in 6..9->40;else->Int.MIN_VALUE })
            check(ready.floor(i)==when(i) { in 0..4->51;in 5..9->52;else->Int.MIN_VALUE })
        }
        check(!ready.ringsAfter(null) && !ready.ringsAfter(ready))
        p[24]=1
        p[25]=1
        p[26]=239
        check(ready.ringsAfter(view()) && "222, 49" in view().hint)
        p[16]++
        check(!ready.ringsAfter(view()))
        p[16]--
        p[26]=207
        check(!ready.ringsAfter(view()))
        p[24]=3
        p[25]=3
        val lim=ChorusglassArt.LIMIT
        val room=LumenQuadBatch(lim)
        val full=LumenQuadBatch(lim,1)
        fun paint(b:LumenQuadBatch,w:Float,h:Float,motion:Boolean,cx:Double=220.5)=
            ChorusglassArt.draw(b,w,h,cx,50.0,32f,view(),motion)
        check(!paint(full,512f,384f,true) && full.count==0 && full.dropped==0)
        room.artReady=false
        check(!paint(room,512f,384f,true))
        room.artReady=true
        check(!paint(room,512f,384f,true,800.0) && room.count==0)
        for((w,h) in listOf(432f to 204f,740f to 668f)) {
            val views=mutableSetOf<Int>()
            for(stage in 0..4) {
                p[25]=stage
                p[24]=when(stage) { 0->0;1->1;else->3 }
                p[23]=if(stage==4)128 else 192
                var still:FloatArray?=null
                var count=0
                for(tick in 0..239 step 3) {
                    p[26]=tick
                    room.clear()
                    check(paint(room,w,h,true) && room.count in 1..lim && room.dropped==0)
                    val f=room.floats.copyOf(room.count*16)
                    check(f.all { it.isFinite() })
                    if(stage==3)views.add(f.contentHashCode())
                    room.clear()
                    check(paint(room,w,h,false) && room.count in 1..lim && room.dropped==0)
                    val snapshot=room.floats.copyOf(room.count*16)
                    if(still==null) { still=snapshot;count=room.count }
                    else check(count==room.count && still.contentEquals(snapshot))
                }
            }
            check(views.size>1)
        }
    }
}
