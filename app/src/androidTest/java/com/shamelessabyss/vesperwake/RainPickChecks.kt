// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SurveyorStride

/** Check the same packed pixels sampled by the field, on both facings. */
internal object RainPickChecks {
    fun verify(rgba:ByteArray) {
        check(rgba.size==512*512*4)
        val poses=TrailPose.entries.filter { it.rainruff }
        check(poses.map { it.rainStep } == (0..5).toList())
        for(p in poses)for(left in listOf(false,true))for(better in listOf(false,true)) {
            val b=LumenQuadBatch(1)
            val d=if(left)-1 else 1
            Lanternfen.pick(b,16f+d*Sailstep.pickX(p),24f+Sailstep.pickY(p),32f,left,better,
                SurveyorStride.Pose.NEUTRAL,0f,true)
            check(b.count==1 && b.dropped==0)
            val f=b.floats
            // Resolve the live quad at hero pixel centres, including westward mirroring.
            fun visible(x:Int,y:Int):Boolean {
                val h=((if(left)31-x else x)+.5f-f[0])/(f[2]-f[0])
                val v=(y+.5f-f[1])/(f[3]-f[1])
                if(h<0 || h>=1 || v<0 || v>=1)return false
                val tx=(512*(f[4]+h*(f[6]-f[4]))).toInt()
                val ty=(512*(f[5]+v*(f[7]-f[5]))).toInt()
                return (rgba[4*(ty*512+tx)+3].toInt() and 255)>=64
            }
            val context="$p left=$left upgraded=$better"
            var grip=0
            for(y in 22..26)for(x in 25..29)if(visible(x+p.handX,y+p.handY))grip++
            check(grip>=10) { "$context grip=$grip" }
            for(y in 10..13)for(x in 15..25)
                check(!visible(x+p.headX,y+p.headY)) { "$context visor at $x $y" }
            fun bead(x:Int,y:Int) {
                for(i in 0..1)for(j in 0..1)check(!visible(x+i,y+i+j)) { "$context droplet" }
            }
            fun spray(x:Int,y:Int) {
                for(i in 0..1)check(!visible(x+2+i,y) && !visible(x+i,y+1)) { "$context spray" }
            }
            when(p.rainStep) {
                1 -> bead(28,12)
                2 -> bead(29,15)
                3 -> { spray(24,5); bead(26,17) }
                4 -> { spray(26,2); bead(29,18) }
                5 -> bead(29,6)
            }
        }
    }
}
