// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Read the foreground clearance and both banks from the actual quad stream. */
internal object BellPaintChecks {
    fun verify() {
        val b = LumenQuadBatch(96)
        val page = IntArray(28).apply {
            this[0]=HorizonWindow.MAGIC
            this[1]=1 shl 6
            this[16]=-5
            this[17]=4
            this[24]=this[1]
            this[26]=this[1]
        }
        val window = HorizonWindow()
        var revision=0L
        fun mark(v:Int,on:Boolean):HorizonMark {
            page[2]=if(on)page[1] else 0
            page[3]=v shl 18
            val m=window.sample(71L,10L,-5,++revision,page[24]){ page.copyInto(it);true }.single()
            check(m.slot==6 && m.variant==v && m.restored==on)
            return m
        }
        // At contact, x=480 is the centre, y=288 is the floor and one
        // architectural pixel is six screen pixels. Exclude the pennant.
        fun draw(m:HorizonMark,tier:Int,tick:Long):Int {
            b.clear()
            LandmarkPaint.draw(b,listOf(m),480f,270f,-4.5,3.25,24f,tick,.75f,false,tier)
            check(b.count==when(tier){800->26;1600->37;else->65})
            check(b.criticalDrops==0 && b.dropped==0 && b.attempted==b.count)
            val f=b.floats
            check(f[(b.count-4)*16]==480f+6*(if(m.variant<4)-9 else 10))
            // The full star's two strokes stay clear of the inward flag tip.
            for(j in b.count-8 until b.count-6) {
                check(if(m.variant<4)f[16*j]>=474f else f[16*j+2]<=540f)
            }
            var hash=1
            for(i in 0 until b.count-6){
                val p=i*16
                check(f[p]>=396f && f[p+2]<=564f && f[p]<f[p+2] && f[p+1]<f[p+3])
                check(f[p+2]<=432f || f[p]>=528f || f[p+3]<=96f) { "TRL1 clearance at $i" }
                for(j in 0..3)hash=31*hash+f[p+j].toRawBits()
            }
            return hash
        }
        // A different flag or tint must never count as a different building.
        fun outline():List<Float> {
            val result=ArrayList<Float>(76)
            for(row in 0..37) {
                val y=288f-(row+.5f)*6f
                var west=480f
                var east=480f
                for(j in 0 until b.count-6) {
                    val p=j*16
                    if(b.floats[p+1]<=y && b.floats[p+3]>y){
                        west=minOf(west,b.floats[p])
                        east=maxOf(east,b.floats[p+2])
                    }
                }
                result.add(west)
                result.add(east)
            }
            return result
        }
        val shapes=HashSet<List<Float>>()
        for(v in 0..7) {
            val open=mark(v,false)
            val repaired=mark(v,true)
            draw(open,800,0)
            check(shapes.add(outline())) { "Repeated Wind Bells outline at variant $v" }
            for(tier in intArrayOf(800,1600,2048,4096,8192)){
                val before=draw(open,tier,0)
                check(before==draw(open,tier,60))
                val parked=draw(repaired,tier,0)
                check(parked!=before && parked!=draw(repaired,tier,60))
                check(parked!=draw(repaired,tier,120))
                check(parked==draw(repaired,tier,240))
                check(parked==draw(repaired,tier,0))
                check(before==draw(mark(v,false),tier,60))
            }
        }
    }
}
