// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object WellriseChecks {
    fun verify() {
        fun page(mode:Int=1,remaining:Int=0,side:Int= -1,tick:Int=0)=
            intArrayOf(0x53494c31,-131,1,5,side,0,0,tick,1000,1000,3,0,mode,remaining).copyOf(28)
        for(p in listOf(page(-1),page(4),page(0,1),page(1,3),page(2,5),page(3,0),
            page(3,64),page().apply{this[8]--},page().apply{this[9]--;this[3]=4}))
            check(Chandelier.read(p)==null)
        val exact=LumenQuadBatch(31,7)
        val tight=LumenQuadBatch(30,7)
        val still=LumenQuadBatch(24)
        val ref=LumenQuadBatch(24)
        for(side in intArrayOf(-1,1))for(mode in 0..3) {
            for(tick in 0..239) {
                val words=page(mode,if(mode==3)1+tick%63 else 0,side,tick)
                val cap=checkNotNull(Chandelier.read(words))
                words.fill(0)
                check(cap.pan && cap.well==mode && !cap.tuned)
                if(mode==1)check(cap.washHint.contains("${-131+side}, -3"))
                if(mode==2)check(cap.washHint.contains("Jump"))
                val height=if(mode==3)-14.0 else .28
                fun draw(b:LumenQuadBatch,animate:Boolean) {
                    b.clear()
                    cap.drawWell(b,480f,330f,-130.5+2*side,height,32f,height,animate)
                    check(b.dropped==0 && b.criticalDrops==0)
                }
                draw(exact,true)
                draw(tight,true)
                draw(still,false)
                if(tick==0)draw(ref,false)
                check(tight.count==0 && exact.count==if(mode==0)0 else 24)
                check(still.count==exact.count && still.floats.contentEquals(ref.floats))
                for(i in 0 until exact.count) {
                    val j=i*16
                    val f=exact.floats
                    check(f[j]<f[j+2] && f[j+1]<f[j+3])
                    check(f[j] in 400f..560f && f[j+1] in 146f..405f)
                }
                if(tick==80 && mode!=0)check(!exact.floats.contentEquals(still.floats))
                exact.clear()
                cap.drawWell(exact,480f,330f,80.0,height,32f,height,true)
                check(exact.count==0)
            }
        }
    }
}
