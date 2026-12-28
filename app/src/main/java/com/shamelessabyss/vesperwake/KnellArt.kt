// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** One confirmed double cut. The two chips are a receipt, never loose
 * pickups. A late or repeated frame only samples the original strike. */
internal object KnellArt {
    const val LIMIT=32

    fun draw(b:LumenQuadBatch,x:Float,y:Float,u:Float,age:Int,iron:Boolean):Boolean {
        if(age !in 0..29 || u !in 1f..2048f || x !in -65536f..65536f ||
            y !in -65536f..65536f || !b.canFitScene(LIMIT))return false
        val p=u/32
        // The warm after-ring parts at the impact. Leave the middle of
        // the tile clear again before the two fragments reach the apex.
        if(age<13) {
            val tint=(13-age)*19 shl 24
            val run=(4+age)*p
            val gap=age*p
            val gold=tint or 0xffb450
            val fire=tint or 0xfff5ae
            b.rect(x-run,y-p,x-gap,y+p,gold)
            b.rect(x+gap,y-p,x+run,y+p,gold)
            b.rect(x-p,y-(8-age*.44f)*p,x+p,y+(6-age*.3f)*p,fire)
            b.rect(x-3*p,y-p,x+3*p,y+p,fire)
        }
        val size=p*minOf(1f,.625f+age*.125f)
        val fade=minOf(255,(30-age)*22)
        val split=maxOf(0,age-18)
        for(dir in -1..1 step 2) {
            // Two parabolas, with a lower, later crown on the right.
            val rise=if(dir<0)age*(31-age)/7f else age*(34-age)/10f
            val cx=x+dir*p*(6+age*.65f)
            val cy=y-rise*p
            val tint=fade shl 24
            // Disjoint mineral faces keep their value when the chip
            // separates. The outer planes shed first, then the core.
            fun plane(l:Int,t:Int,r:Int,h:Int,top:Int,bottom:Int) {
                val drift=split*(l+r)*.03f
                val lift=split*(abs(l+r)*.04f+.25f)
                val a=cx+dir*(l+drift)*size
                val z=cx+dir*(r+drift)*size
                b.gradient(minOf(a,z),cy+(t-lift)*size,maxOf(a,z),cy+(h-lift)*size,
                    tint or top,tint or bottom)
            }
            if(iron) {
                // Hammered blue iron. A broad table reflects the sky,
                // a smoky bevel under it catches the floor.
                plane(-8,-1,-6,3,0x9cc8df,0x425081)
                plane(-6,-4,-4,5,0xc6eaff,0x697cb3)
                plane(-4,-6,-2,-4,0xdaffff,0xa2d8f5)
                plane(-4,-4,-2,4,0x9ecdeb,0x52679b)
                plane(-4,4,-2,7,0x455a92,0x34375e)
                plane(-2,-6,3,-3,0xb1d0ed,0xfaffff)
                plane(-2,-3,3,3,0x76a1d0,0xccf7ff)
                plane(-2,3,3,7,0x739acf,0x364771)
                plane(3,-5,6,-2,0xebffff,0x9fd1ef)
                plane(3,-2,6,5,0x9dc4e2,0x4c5c9b)
                plane(6,-3,8,3,0x5d79ae,0x373f75)
                plane(8,-2,9,2,0x8cbfdb,0x5a74a0)
            } else {
                // Flint. A dark bite below the tip, a milky fracture
                // down one edge and a small thorn facing inward.
                plane(-6,-2,-5,3,0xfae0ff,0x8e6ab1)
                plane(-5,0,-3,5,0xae8acc,0x604886)
                plane(-3,-2,-1,6,0x9474be,0x453063)
                plane(-1,-4,1,1,0xb59ddd,0xf4d8ff)
                plane(-1,1,1,8,0xb781c4,0x59447e)
                plane(1,-6,3,-3,0xf9e5ff,0xc5a1f2)
                plane(1,-3,3,2,0x8661ad,0xad90e7)
                plane(1,2,3,7,0x7856af,0x493668)
                plane(3,-8,5,-4,0xe7c4ff,0x9470c5)
                plane(3,-4,5,4,0x55407b,0x9773cb)
                plane(5,-10,6,-6,0xfff1ff,0xdeaffb)
                plane(5,-6,6,0,0x76539f,0x433364)
            }
            // A travelling glint carries the last speck of the metal.
            val phase=abs(age-if(dir<0)9 else 14)
            val span=if(phase<4)5-phase else 1
            val glint=cx+dir*(if(iron)3 else 0)*size
            val rim=cy-(if(iron)5 else 3)*size-split*p
            val light=tint or if(iron)0xffc964 else 0xeab5ff
            b.rect(glint-span*size,rim-size,glint+span*size,rim+size,light)
            b.rect(glint-size,rim-(span+1)*size,glint+size,rim+(span+1)*size,tint or 0xfff6d9)
        }
        return true
    }
}
