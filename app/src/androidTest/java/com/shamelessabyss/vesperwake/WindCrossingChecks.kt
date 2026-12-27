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
            check(!road.displaysSkyGuide(text,fullStrip=false))
            if(duel!=0)check(!road.skyNotice && !road.displaysSkyGuide(text,fullStrip=true))
            else check(road.displaysSkyGuide(text,fullStrip=true))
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
        // Stop the camera on either side of the crossing and return to the
        // first view. No extra commands, drift, stale light or phantom pier.
        for(tier in 1..4) for(pose in 4..7) for(u in listOf(14f,26f,51f)) {
            val a=IntArray(28).apply {
                this[27]=0x54524c31
                this[0]=69
                this[2]=1
                this[3]=13
                this[4]=-83
                this[5]=-84
                this[6]=76 or (pose shl 16)
                this[7]=1
                this[13]=1
                this[20]=0x534b03
                this[21]=26
                this[22]=-111
                this[24]=tier
            }
            val road=WaterRoad(a,1L)
            for(near in listOf(false,true,false,true)){
                val b=LumenQuadBatch(9,8)
                val cy=if(near)-110.25 else -84.25
                road.horizon(b,325f,370f,19.75,cy,u,817)
                check(b.count==1 && b.dropped==0)
                check(b.floats[0]==325f+(if(near)6.75f else -6.25f)*u)
                check(b.floats[1]==370f+(if(near)-.75f else 1.25f)*u)
                check(b.floats[6]==76f && b.floats[7]==(if(near)pose else 7).toFloat())
                check(b.floats[12]==(if(near)tier+1 else tier).toFloat())
            }
        }
        check("Upper wind" in cue(0,0,0,64))
        check("Star Warden" in cue(5,0,0,60))
        println("WIND_CROSSINGS_PASS four shelves, landing, guide priority and classic gust")
    }
}
