// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Inspect the actual field stream. No phone, player input or save writes. */
internal object StarwellPaintChecks {
    fun verify() {
        // HZN1 at the two Tiny test banks, seeds -33 (west) and 83 (east).
        val page=intArrayOf(0x485a4e31,144,0,20480,0,0,0,0,0,0,0,0,-384,8,0,0,0,0,
            -339,4,0,0,16,16,16,0,16,0)
        val window=HorizonWindow()
        fun read(t:Long,lit:Boolean):HorizonMark {
            page[2]=if(lit)16 else 0
            return window.sample(1,t,page[12],t,16){page.copyInto(it);true}.single{it.slot==4}
        }
        val a=read(666,false)
        val b=read(667,true)
        check(!a.restored && b.restored && b.socket==1 && b.variant==5)
        page[3]=12591104
        page[12]=384
        page[18]=304
        page[19]=6
        page[22]=0
        page[25]=128
        val east=read(821,true)
        check(east.known && east.restored && east.socket==-1 && east.variant==2)
        val queue=LumenQuadBatch(116,20)
        val f=queue.floats
        fun frame(mark:HorizonMark,tier:Int,t:Long=0,d:Double=0.0):Int {
            queue.clear()
            val limit=LandmarkPaint.reservation(1,tier)
            queue.holdForLater(96-limit)
            LandmarkPaint.draw(queue,listOf(mark),480f,270f,mark.x+.5-d,mark.y-.75,24f,t,.7f,true,tier)
            check(queue.count<=limit && queue.attempted==queue.count && queue.dropped==0 && queue.criticalDrops==0)
            if(d!=0.0)return queue.count
            val tail=if(mark.socket==0)0 else if(mark.restored)1 else 5
            val end=queue.count-6-tail
            val cloth=(end+2)*16
            check(f[cloth]==480f+6*(if(mark.variant<4)-3 else -1))
            check(f[cloth+8]>f[cloth+9] && f[cloth+24]<f[cloth+25])
            if(tail==5) {
                val ring=16*(queue.count-5)
                check(f[ring]==468f+48*mark.socket && f[ring+1]==192f)
                check(f[ring+2]-f[ring]==24f && f[ring+19]==216f)
            }
            if(tail>0) {
                val foot=(queue.count-1)*16
                check(f[foot]+f[foot+2]==960f && f[foot+3]==288f)
            }
            var hash=1
            var piles=0
            for(j in 0 until end) {
                val p=j*16
                check(f[p]>=378f && f[p+2]<=582f && f[p]<f[p+2])
                check(f[p+1]>=36f && f[p+3]<=360f && f[p+1]<f[p+3])
                if(f[p+3]>288f) {
                    check(f[p+3]==360f && (f[p]<480f)==(mark.x<0))
                    piles++
                }
                // Central two-tile casting lane and both physical sockets.
                check(f[p+2]<=420f || f[p]>=540f || f[p+3]<=240f)
                if(f[p+1]<216f && f[p+3]>192f) {
                    check(f[p+2]<=420f || f[p]>=444f)
                    check(f[p+2]<=516f || f[p]>=540f)
                }
                for(k in 0..3)hash=31*hash+f[p+k].toRawBits()
            }
            check(piles==1)
            return hash
        }
        // The working star adds four quads, replacing the four socket strokes.
        val crowns=HashSet<List<Float>>()
        for(v in 0..7) {
            val open=a.copy(variant=v)
            frame(open,800)
            val outline=ArrayList<Float>()
            for(row in 20..40) {
                val y=288f-(row+.5f)*6
                var l=480f
                var r=480f
                for(i in 0 until queue.count-11) {
                    val p=i*16
                    if(f[p+1]<=y && y<f[p+3]) {
                        l=minOf(l,f[p])
                        r=maxOf(r,f[p+2])
                    }
                }
                outline.add(l)
                outline.add(r)
            }
            check(crowns.add(outline))
            for(side in listOf(b,east))for(tier in intArrayOf(800,1600,2048,8192)) {
                val paid=side.copy(variant=v)
                val dark=paid.copy(restored=false)
                val waiting=frame(dark,tier)
                val count=queue.count
                check(waiting==frame(dark,tier,75) && waiting==frame(paid.forPage(false),tier))
                val star=frame(paid,tier)
                check(star!=waiting && count==queue.count)
                check(star!=frame(paid,tier,75) && star!=frame(paid,tier,225))
                check(star==frame(paid,tier,300) && star==frame(paid,tier))
                check(waiting==frame(dark,tier))
                for(d in doubleArrayOf(-11.0,11.0,71.0,91.0,115.0))
                    check(frame(paid,tier,75,d)>0 && frame(dark,tier,75,d)>0)
                check(frame(paid,tier,75,128.0)==0)
            }
        }
    }
}
