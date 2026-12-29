// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object DownstepChecks {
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
        for(base in TrailPose.entries) for(i in -1..2) {
            val actual=Downstep.layer(base,hero,i,true)
            val expected=when {
                i==0 && base==TrailPose.AIR_APEX -> TrailPose.DOWNSTEP_0
                i==1 && base==TrailPose.AIR_TIP -> TrailPose.DOWNSTEP_1
                else -> base
            }
            check(actual==expected)
            check(Downstep.layer(base,hero,i,false)==base)
            for(blocked in prior) check(Downstep.layer(base,blocked,i,true)==base)
        }
        val step=Downstep()
        for(sign in listOf(-1,1)) {
            fun depart(dx:Double=.11, y:Double=.018, tick:Long=101L, flags:Int=5):Int {
                step.clear()
                check(step.observe(100L,0.0,0.0,flags and 4!=0,flags and 1!=0,true)==-1)
                return step.observe(tick,dx*sign,y,false,false,true)
            }
            for(flags in 0..4) check(depart(flags=flags)==-1)
            for(dx in listOf(0.0,.23,Double.NaN)) check(depart(dx=dx)==-1)
            for(dy in listOf(-.282,0.0,.27,Double.POSITIVE_INFINITY)) check(depart(y=dy)==-1)
            check(depart(tick=103L)==-1)
            check(depart()==0)
            check(step.observe(101L,sign*.11,.018,false,false,true)==0)
            check(step.observe(102L,sign*.11,.054,false,false,true)==0)
            check(step.observe(103L,sign*.11,.108,false,false,true)==1)
            check(step.observe(104L,sign*.11,.18,false,false,false)==-1)
            check(step.observe(105L,sign*.11,.27,false,false,true)==-1)
            check(depart()==0)
            check(step.observe(102L,sign*.22,.054,false,true,true)==-1)
        }
    }
}
