// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object WindCrossingChecks {
    fun verify() {
        fun cue(tier:Int,dx:Int,dy:Int,verb:Int,paid:Int=1,hand:Int=1,duel:Int=0):String {
            val a=IntArray(28)
            a[27]=0x54524c31
            a[2]=1
            a[3]=-372
            a[4]=-118
            a[7]=paid
            a[8]=dx
            a[9]=dy
            a[11]=hand
            a[13]=1
            a[20]=0x534b03
            a[21]=a[3]+if(tier%2==0)12 else -13
            a[22]=a[4]-60
            a[24]=tier
            a[0]=verb
            val wild=IntArray(28)
            wild[0]=0x574c4431
            wild[14]=duel
            val road=WaterRoad(a,1L,wild)
            val text=road.status().orEmpty()
            if(duel!=0)check(!road.skyNotice && !road.displaysSkyGuide(text))
            return text
        }
        for(tier in 1..4) {
            val name=listOf("Zephyr","Empyrean","Thunderwreath","Astral")[tier-1]
            val left=tier%2==1
            val toward=if(left)1 else -1
            check(name in cue(tier,0,0,64))
            check("one block" in cue(tier,0,0,63,0))
            check("Bring" in cue(tier,0,0,77,0,0))
            check("Catch" in cue(tier,0,-18,64))
            check("straight" in cue(tier,0,-43,69))
            check((if(left)"Edge W 7" else "Edge E 6") in cue(tier,toward*3,-46,69))
            check("Wait for the rim" in cue(tier,if(left)10 else -9,-60,69))
            check((if(left)"Steer W 10" else "Steer E 9") in cue(tier,toward*3,-62,69))
            check("Release" in cue(tier,if(left)13 else -12,-64,60))
            check("Repair" !in cue(tier,0,-1,60,duel=1))
        }
        check("Upper wind" in cue(0,0,0,64))
        check("Star Warden" in cue(5,0,0,60))
        println("WIND_CROSSINGS_PASS four shelves, landing, guide priority and classic gust")
    }
}
