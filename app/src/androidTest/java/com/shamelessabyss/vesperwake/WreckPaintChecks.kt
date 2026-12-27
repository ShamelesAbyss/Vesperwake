// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object WreckPaintChecks {
    fun verify() {
        val b=LumenQuadBatch(96)
        val page=IntArray(28).apply {
            this[0]=HorizonWindow.MAGIC
            this[1]=1 shl 5
            this[15]=4
            this[24]=this[1]
        }
        val window=HorizonWindow()
        var revision=0L
        fun mark(v:Int,side:Int,lit:Boolean):HorizonMark {
            page[2]=if(lit)page[1] else 0
            page[3]=v shl 15
            page[14]=side*207
            val m=window.sample(71L,10L,page[14],++revision,page[24]){ page.copyInto(it); true }.single()
            check(m.slot==5 && m.variant==v && m.restored==lit && m.x==page[14])
            return m
        }
        // At contact, x=480 is the bank centre. The cloth follows the
        // prevailing wind, so only compare buildings and the flagstaff.
        fun draw(m:HorizonMark,tier:Int,tick:Long):Int {
            b.clear()
            LandmarkPaint.draw(b,listOf(m),480f,270f,m.x+.5,3.25,24f,tick,.75f,false,tier)
            check(b.count==when(tier){
                800->29
                1600->if(m.restored)45 else 44
                else->if(m.restored)67 else 65
            })
            check(b.criticalDrops==0 && b.dropped==0 && b.attempted==b.count)
            val f=b.floats
            val staff=(b.count-6)*16
            check(if(m.x<0)f[staff]>480 else f[staff+2]<480)
            // Glass occupies the tenth command even when the lowered
            // pennant reaches the lantern on a short viewport.
            check(f[staff]==f[9*16+2])
            var hash=1
            for(i in 0..staff step 16) {
                check(f[i]>=384 && f[i+2]<=576 && f[i]<f[i+2] && f[i+1]<f[i+3])
                for(j in 0..3)hash=31*hash+f[i+j].toRawBits()
            }
            return hash
        }
        // Occupied architectural pixels only, ignoring dye, clock, flags
        // and extra trim so a palette change cannot pass as a new form.
        fun outline():List<Int> {
            val f=b.floats
            return List(32){ row ->
                var bits=0
                val y=288-(row+.5f)*6
                for(j in 0 until b.count-6){
                    val i=j*16
                    if(y>=f[i+1] && y<f[i+3])for(col in 0..31) {
                        val x=384+(col+.5f)*6
                        if(x>=f[i] && x<f[i+2])bits=bits or (1 shl col)
                    }
                }
                bits
            }
        }
        val shapes=HashSet<List<Int>>()
        for(v in 0..7) {
            val unlit=mark(v,1,false)
            draw(unlit,800,0)
            check(shapes.add(outline())) { "Repeated Dreadtide outline at $v" }
            for(tier in intArrayOf(800,1600,2048,4096,8192)) {
                val east=mark(v,1,true)
                val west=mark(v,-1,true)
                val parked=draw(east,tier,0)
                val right=b.floats.copyOf((b.count-6)*16)
                draw(west,tier,0)
                for(i in right.indices step 16) {
                    check(right[i]+b.floats[i+2]==960f && right[i+2]+b.floats[i]==960f)
                    check(right[i+1]==b.floats[i+1] && right[i+3]==b.floats[i+3])
                }
                check(parked!=draw(east,tier,60) && parked!=draw(east,tier,120))
                check(parked==draw(east,tier,240))
                check(draw(unlit,tier,0)==draw(unlit,tier,60))
                check(parked==draw(east,tier,0))
            }
        }
    }
}
