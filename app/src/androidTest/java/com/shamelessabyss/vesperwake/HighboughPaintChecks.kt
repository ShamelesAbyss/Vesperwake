// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Exercise the same HZN1 decoder, projected grove and lamp strokes as the field. */
internal object HighboughPaintChecks {
    fun verify() {
        val window=HorizonWindow()
        val page=IntArray(28).apply {
            this[0]=HorizonWindow.MAGIC
            this[1]=1
            this[4]=-57
            this[5]=9
            this[23]=1
            this[24]=1
            this[26]=1
        }
        var rev=0L
        fun mark(v:Int,lit:Boolean):HorizonMark {
            page[2]=if(lit)1 else 0
            page[3]=v
            page[22]=v and 1
            return window.sample(5L,7L,-57,++rev,1){ page.copyInto(it);true }.single()
        }
        val b=LumenQuadBatch(116,20)
        val f=b.floats
        fun frame(m:HorizonMark,tier:Int,tick:Long,d:Double=0.0):Int {
            val limit=LandmarkPaint.reservation(1,tier)
            b.clear()
            b.holdForLater(96-limit)
            LandmarkPaint.draw(b,listOf(m),480f,270f,-56.5-d,8.25,24f,tick,.37f,true,tier)
            check(b.attempted==b.count && b.dropped==0 && b.criticalDrops==0)
            check(b.count in 1..limit)
            val tail=if(m.socket==0)0 else if(m.restored)1 else 5
            val end=b.count-tail-6
            if(d!=0.0)return b.count
            // At contact, units are six pixels. Exclude the pennant and
            // real lamp strokes from the geometry and animation hashes.
            check(f[16*(end+2)]==420f)
            if(tail==5) {
                val stroke=16*(b.count-5)
                check(f[stroke]==468f+m.socket*48 && f[stroke+1]==192f)
            }
            var hash=1
            for(j in 0 until end) {
                val p=16*j
                check(f[p] in 378f..582f && f[p]<f[p+2] && f[p+2]<=582f)
                check(f[p+1]>=36f && f[p+1]<f[p+3] && f[p+3]<=288f)
                if(f[p+1]<216f && f[p+3]>192f) {
                    check(f[p+2]<=420f || f[p]>=444f) { "West socket obscured" }
                    check(f[p+2]<=516f || f[p]>=540f) { "East socket obscured" }
                }
                check(f[p+2]<=444f || f[p]>=516f || f[p+3]<=234f) { "Grove floor obstructed" }
                for(k in 0..3)hash=31*hash+f[p+k].toRawBits()
            }
            return hash
        }

        // Read the east crown relative to the deck, independent of flag,
        // window colour and floor height. The eight poses differ at low LOD.
        fun crown(v:Int):List<Float> = List(18) { row ->
            val y=288f-(16+(v and 3)+row+5.5f)*6f
            var right=480f
            for(j in 0 until b.count-11) {
                val p=j*16
                if(f[p+1]<=y && y<f[p+3])right=maxOf(right,f[p+2])
            }
            right
        }
        val crowns=HashSet<List<Float>>()
        for(v in 0..7) {
            val open=mark(v,false)
            val lit=mark(v,true)
            check(open.known && open.slot==0 && lit.restored && lit.socket in listOf(-1,1))
            frame(open,800,0)
            val profile=crown(v)
            check(crowns.add(profile)) { "Repeated Moonfir crown $v" }
            for(tier in intArrayOf(800,1600,2048,4096,8192)) {
                val empty=frame(open,tier,0)
                check(empty==frame(open,tier,36))
                check(empty==frame(lit.forPage(false),tier,36))
                val raised=frame(lit,tier,0)
                check(raised!=empty && raised!=frame(lit,tier,36))
                check(raised==frame(lit,tier,0))
                check(empty==frame(mark(v,false),tier,36))
                for(d in doubleArrayOf(-11.0,11.0,71.0,91.0,115.0)) {
                    frame(open,tier,36,d)
                    frame(lit,tier,36,d)
                }
            }
        }
    }
}
