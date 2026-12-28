// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object HighstepChecks {
    fun verify() {
        val s=HeroHighstep()
        val live=IntArray(28).also { it[7]=100 }
        fun actor(guard:Int=0,cast:Int=0)=RootsPanel(0,live,IntArray(0),IntArray(0),
            guarding=guard,castX=cast)
        val hero=actor()
        for(side in intArrayOf(-1,1)) {
            fun start() {
                s.clear()
                check(s.observe(10,0.0,3.277,true,true)==-1)
                check(s.observe(11,side*.11,2.28,true,true)==0 && s.left==(side<0))
            }
            for(stop in 1..8) {
                start()
                for(i in 0..7) {
                    val x=side*.11*minOf(i+1,stop)
                    val tick=11L+i
                    repeat(2) { check(s.observe(tick,x,2.28,true,true)==i) }
                    val body=if(i<stop)TrailPose.RUN_0 else TrailPose.REST
                    check(PivotStep.rise(body,s.frame,hero,true).slot==253+i)
                    check(PivotStep.rise(body,s.frame,hero,false)==body)
                    check(PivotStep.rise(body,s.frame,actor(1),true)==body)
                    check(PivotStep.rise(body,s.frame,actor(cast=810),true)==body)
                    check(PivotStep.rise(TrailPose.FLECHE,s.frame,hero,true)==TrailPose.FLECHE)
                }
                check(s.observe(19,side*.11*stop,2.28,true,true)==-1)
            }
            start()
            check(s.observe(12,side*.22,1.28,true,true)==0)
            check(s.observe(13,side*.11,1.28,true,true)==-1)
            start()
            check(s.observe(13,side*.22,2.28,true,true)==-1)
            start()
            check(s.observe(12,side*.22,2.28,false,true)==-1)
            start()
            check(s.observe(12,side*.22,2.28,true,false)==-1)
            start()
            check(s.observe(12,side*.33,2.28,true,true)==-1)
            start()
            check(s.observe(11,side*.22,2.28,true,true)==-1)
            val pivot=HeroPivot()
            var x=0.0
            for(i in 0..18) {
                val evading=i in 1..10
                if(evading)x+=side*(.32-.02*i)
                check(pivot.observe(i.toLong(),x,2.28,true,!evading)==-1)
            }
        }
        s.clear()
        check(s.observe(0,1.0,1.28,true,true)==-1)
        for((i,y) in listOf(.28,-.47,-2.0,Double.NaN).withIndex())
            check(s.observe(i+1L,1.0,y,true,true)==-1)
    }
}
