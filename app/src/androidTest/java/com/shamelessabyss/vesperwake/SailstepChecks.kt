// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object SailstepChecks {
    fun verify() {
        fun kit(life:Int=70, mount:Boolean=false, hook:Boolean=false, guard:Int=0,
                low:Boolean=false, x:Int=0, y:Int=0, action:Int=0, ford:Fordlight?=null) =
            RootsPanel(0,IntArray(28).apply { this[7]=life },IntArray(0),IntArray(0),
                riding=mount,hooked=hook,guarding=guard,crouched=low,castX=x,castY=y,castWord=action,ford=ford)
        val hero=kit()
        val water=checkNotNull(Fordlight.read(IntArray(28).apply {
            this[0]=0x464f5231;this[3]=750;this[4]=750;this[5]=750;this[6]=1
        }))
        val prior=listOf(null,kit(0),kit(mount=true),kit(hook=true),kit(guard=1),
            kit(low=true),kit(x=508),kit(y=1),kit(action=1),kit(ford=water))
        for(base in TrailPose.entries) {
            val leap=Sailstep.layer(base,hero,true)
            check(Sailstep.layer(base,hero,false)==base)
            for(blocked in prior)check(Sailstep.layer(base,blocked,true)==base)
            if(base.rainruff) {
                val i=base.rainStep
                check(Sailstep.pickX(base)==base.handX+intArrayOf(2,2,2,2,0,0)[i])
                check(Sailstep.pickY(base)==base.handY+intArrayOf(-2,-2,-2,-1,-2,1)[i])
            } else if(!base.sailstep) {
                check(Sailstep.pickX(base)==base.handX)
                check(Sailstep.pickY(base)==if(base.alive)base.handY else base.chest)
            }
            if(base.slot !in 84..90)check(leap==base)
            else {
                val i=base.slot-84
                check(leap.sailstep && leap.sailStep==i && leap.slot==342+i)
                check(leap.airborne && leap.alive && !leap.gait && !leap.working && !leap.combat)
                check(leap.facesLeft(true,null) && !leap.facesLeft(false,null))
                check(Sailstep.pickY(leap)==leap.headY-4)
                check(Sailstep.pickX(leap)-leap.handX in 0..2)
                check(leap.heelY==intArrayOf(43,40,36,34,35,37,40)[i])
                check(leap.toeY==intArrayOf(38,36,34,35,37,40,43)[i])
            }
        }
        val step=Sailstep()
        for(sign in listOf(-1,1)) {
            fun launch(dx:Double=.11,dy:Double= -.282,age:Long=1L,support:Int=3):Boolean {
                step.clear()
                check(!step.observe(0,0.0,0.0,support and 1!=0,support and 2!=0,true))
                return step.observe(age,dx*sign,dy,false,false,true)
            }
            for(foot in 0..2)check(!launch(support=foot))
            for(dx in listOf(.0,.0899,.121,Double.NaN))check(!launch(dx=dx))
            for(dy in listOf(-.44,-.19,0.0,.018,Double.POSITIVE_INFINITY))check(!launch(dy=dy))
            check(!launch(age=2) && launch(.09) && launch(.12,-.42))
            check(launch() && step.observe(1,.11*sign,-.282,false,false,true))
            for(i in 2..64)check(step.observe(i.toLong(),i*.11*sign,-.282+i*.01,false,false,true))
            check(!step.observe(65,65*.11*sign,.38,false,false,true))
            for(dx in listOf(-.11,.0,.08)) {
                check(launch())
                check(!step.observe(2,(.11+dx)*sign,-.50,false,false,true))
                check(!step.observe(3,(.22+dx)*sign,-.70,false,false,true))
            }
            check(launch() && !step.observe(2,.22*sign,-.50,false,false,false))
            check(launch() && !step.observe(2,.22*sign,-.50,true,false,true))
            check(launch() && !step.observe(2,.22*sign,-.50,false,true,true))
            check(launch() && !step.observe(3,.22*sign,-.50,false,false,true))
            step.clear()
            check(!step.observe(4,.33*sign,-.71,false,false,true))
        }
    }
}
