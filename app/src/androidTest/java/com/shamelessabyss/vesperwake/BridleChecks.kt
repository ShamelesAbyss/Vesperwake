// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SurveyorFlight
import kotlin.math.abs

internal object BridleChecks {
    fun verify() {
        fun sample(dx:Double=0.0,dy:Double=0.0,phase:Double=0.0,tick:Long=0L,
                   ground:Boolean=true,age:Int= -1,blend:Double=1.0,motion:Boolean=true)=
            Bridle.frame(ground,dx,dy,phase,blend,tick,if(age>=0)SurveyorFlight.Pose.LAND
                else SurveyorFlight.Pose.NONE,age,motion)
        val b=LumenQuadBatch(3,1)
        for(i in 0..15) {
            val p=Bridle.pose(i)
            check(p.bridle && p.rideStep==i && p.slot==278+i && !p.gait && !p.airborne)
            check(p.handX== -2 && p.handY== -1 && p.toe==20 && p.toeY==40)
            for(left in listOf(true,false))for(unit in listOf(9.75f,32f,52.5f)) {
                val floor=Bridle.hoof(100f,10.2f,unit,2.276,true)
                check(floor==kotlin.math.floor(10.2f+3*unit))
                val hub=Bridle.riderY(floor,unit,i)
                val hip=hub+6*unit/32
                check(abs(hip-(floor-BridleArt.seat(i)*unit/32))<.0001f)
                b.clear()
                check(BridleArt.draw(b,300f,floor,unit,left,i))
                check(b.count==2 && b.floats[3]==b.floats[17] && b.floats[19]==floor)
                check((b.floats[4]>b.floats[6])==left)
                b.surveyor(0,300f,hub,unit,left,p)
                check(b.count==3 && b.dropped==0 && b.criticalDrops==0)
                check(!BridleArt.draw(b,300f,floor,unit,left,i) && b.dropped==0)
            }
        }
        check(Bridle.hoof(20f,0f,32f,2.276,false)==20f+.72f*32f)
        for(i in 0..3)check(sample(tick=36L*i)==i)
        for(sign in listOf(-1,1)) {
            for(i in 0..7)check(sample(.155*sign,phase=i/8.0)==4+i)
            check(sample(.155*sign,phase=.01,blend=.2)==11)
            check(sample(.155*sign,phase=.01,blend=1.0)==4)
            check(sample(.155*sign,age=0)==15 && sample(.155*sign,age=1)==15)
            check(sample(.155*sign,age=2)==4)
        }
        check(sample(ground=false,dy= -.352)==12 && sample(ground=false,dy=0.0)==13)
        check(sample(ground=false,dy=.18)==14)
        check(sample(ground=false,dy=.18,motion=false)==0)
        check(sample(dx=Double.NaN)==0 && sample(phase=Double.NaN)==0)
        b.clear()
        check(!BridleArt.draw(b,0f,0f,32f,false,16) && b.count==0)
        val tight=LumenQuadBatch(2,1)
        check(!BridleArt.draw(tight,0f,40f,32f,false,0) && tight.count==0 && tight.dropped==0)
    }
}
