// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Tiny −55, Lantern Supper at 15 and the glass gate at 25, floor 6. */
internal object PrismwayPaintChecks {
    fun verify() {
        val page=intArrayOf(0x485a4e31,392,264,119539712,0,0,0,0,0,0,15,6,0,0,
            0,0,0,0,-48,6,25,6,256,264,264,136,256,512)
        val window=HorizonWindow()
        fun read(t:Long)=window.sample(1,t,25,t,264){page.copyInto(it);true}
        val clear=read(788)
        val a=clear.single { it.slot==3 }
        val b=clear.single { it.slot==8 }
        check(a.linked && b.linked && a.socket==-1 && b.socket==1)
        val batch=LumenQuadBatch(416,20)
        val f=batch.floats
        fun draw(marks:List<HorizonMark>,cx:Double=20.5,tier:Int=2048,tick:Long=0,
                 half:Float=480f,room:Int=LandmarkPaint.reservation(marks.size,tier)):Int {
            batch.clear()
            batch.holdForLater(396-room)
            LandmarkPaint.draw(batch,marks,half,270f,cx,5.25,24f,tick,.6f,true,tier)
            check(batch.dropped==0 && batch.criticalDrops==0 && batch.count==batch.attempted)
            check(batch.count<=room)
            return batch.count
        }
        fun hash(start:Int,end:Int):Int {
            var h=1
            for(j in start*16 until end*16)h=31*h+f[j].toRawBits()
            return h
        }
        val n=draw(clear)
        val body=hash(0,n-16)
        val lit=hash(n-16,n)
        // The line vanishes when a single earth tile interrupts the light.
        // The working lamps, architecture and all three standards remain.
        page[27]=0
        val blocked=read(789)
        check(draw(blocked)==n-16 && hash(0,n-16)==body)
        page[27]=512
        check(draw(read(794))==n && hash(n-16,n)==lit)
        check(draw(clear,tick=30)==n && hash(n-16,n)!=lit)
        check(draw(clear)==n && hash(n-16,n)==lit)
        page[27]=0
        page[2]=8
        val unlit=read(816)
        check(unlit.none{it.linked} && draw(unlit)==n-16+4)
        val ink=LandmarkInk()
        for(m in listOf(a,b))check(ink.impress(m).contentEquals(ink.impress(m.copy(linked=false))))
        val pair=listOf(a,b)
        val silent=draw(listOf(a.copy(linked=false),b))
        check(draw(pair)==silent+16)
        check(draw(listOf(a,b.copy(linked=false)))==silent)
        check(draw(listOf(a,b.copy(known=false)))==silent)
        check(draw(listOf(a,b.copy(y=7)))==silent)
        check(draw(listOf(a,b.copy(x=24)))==silent)
        check(draw(listOf(a,b.copy(socket=0)))==silent-1)
        check(draw(pair,room=44)==draw(listOf(a),room=44))
        val crowded=List(9){slot->when(slot){
            3->a
            8->b
            else->HorizonMark(slot,19,6,7,true,false,1)
        }}
        val dense=draw(crowded)
        check(dense==draw(crowded.map {it.copy(linked=false)})+16)
        // Only one endpoint admitted when a previous layer consumes space.
        check(draw(crowded,room=352)==draw(crowded.map {it.copy(linked=false)},room=352))

        // Physical lamps stay on the grid even when perspective moves the
        // buildings together on a narrow screen. Exercise both render orders.
        for(tier in intArrayOf(800,1600,2048,8192)) {
            for(s in intArrayOf(-1,1))for(t in intArrayOf(-1,1)) {
                val marks=listOf(b.copy(socket=t),a.copy(socket=s))
                for(cx in doubleArrayOf(14.25,20.5,26.75)) {
                    val count=draw(marks,cx,tier,36,120f)
                    val p=(count-16)*16
                    check(f[p]==120f+(a.x+.5+2*s-cx).toFloat()*24f)
                    check(f[p+2]==120f+(b.x+.5+2*t-cx).toFloat()*24f)
                    check(f[p+3]==204f)
                    for(j in count-16 until count) {
                        val i=j*16
                        check(f[i]>=f[p] && f[i+2]<=f[p+2] && f[i+1]>=192f && f[i+3]<=216f)
                        check(f[i]<f[i+2] && f[i+1]<f[i+3])
                    }
                }
            }
            check(draw(pair,86.5,tier)==draw(listOf(a.copy(linked=false),b),86.5,tier))
        }

        // Compare tower outlines at BASE without relying on pennants or tint.
        val towers=HashSet<List<Float>>()
        for(v in 0..7) {
            val mark=listOf(b.copy(variant=v,restored=false,linked=false))
            val end=draw(mark,25.5,800)-11
            val profile=ArrayList<Float>(36)
            for(row in 20..37) {
                var west=480f
                var east=480f
                val y=288f-6*(row+.5f)
                for(j in 0 until end) {
                    val p=j*16
                    if(f[p+1]<=y && f[p+3]>y) {
                        west=minOf(west,f[p])
                        east=maxOf(east,f[p+2])
                    }
                }
                profile.add(west)
                profile.add(east)
            }
            check(towers.add(profile))
            for(tier in intArrayOf(800,1600,2048)) {
                val stop=draw(mark,25.5,tier)-11
                val still=hash(0,stop)
                for(tick in longArrayOf(36,108)) {
                    check(draw(mark,25.5,tier,tick)-11==stop && hash(0,stop)!=still)
                    for(j in 0 until stop) {
                        val p=j*16
                        if(f[p+1]<216f && f[p+3]>192f) {
                            check(f[p+2]<=420f || f[p]>=444f)
                            check(f[p+2]<=516f || f[p]>=540f)
                        }
                    }
                }
                check(draw(mark,25.5,tier)-11==stop && hash(0,stop)==still)
                draw(mark,14.5,tier)
                draw(listOf(a,b.copy(variant=v)),14.5,tier)
            }
        }
    }
}
