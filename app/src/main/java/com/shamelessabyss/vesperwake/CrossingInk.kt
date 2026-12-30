// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** An example for the field guide. No map lookup or promise of a sighting. */
internal object CrossingInk {
    const val W=216
    const val H=64
    const val DESCRIPTION="Field sketch. A banner deer steps across a timber platform toward a fresh sprig."
    fun pixels():IntArray {
        val p=IntArray(W*H)
        fun ink(x:Int,y:Int,c:Int) { p[y*W+x]=c or -0x1000000 }
        fun line(x:Int,y:Int,u:Int,v:Int,c:Int) {
            val n=maxOf(1,abs(u-x),abs(v-y))
            for(i in 0..n)ink(x+(u-x)*i/n,y+(v-y)*i/n,c)
        }
        val night=0x171930
        val plum=0x452544
        val ochre=0xe98f52
        val gold=0xffcf77
        val sun=0xffefd0
        val fern=0x43a38a
        val bud=0xbbffd0
        // Lavender dawn between two stands of firs.
        for(y in 0 until H)for(x in 0 until W) {
            val dx=x-124
            val dy=y-31
            val light=dx*dx+dy*dy
            val stripe=abs(x-110)/22+(42-y)/6
            ink(x,y,when {
                y>=45 -> 0x242742
                light<=15*15 -> if(y in 32..33 || y==38)0xe79c75 else gold
                light<19*19 -> 0xb26a73
                stripe<1 -> 0x996280
                stripe<4 -> 0x644c76
                stripe<7 -> 0x3b3961
                else -> 0x272849
            })
        }
        for(i in 0..40) {
            val x=7+i*5
            val h=3+(i*17+i*i*5)%11+abs(x-110)/6
            for(k in 0 until h) {
                val half=k/6+if(k%5==4)1 else 0
                line(x-half,43-h+k,x+half,43-h+k,if(i%3==2)0x242344 else 0x353252)
            }
        }
        for(i in 0..23)ink(4+(i*79)%207,3+(i*31)%17,0xffdfa4)
        for(i in 0..1) {
            val s=1-2*i
            val a=i*(W-1)
            val r=74-11*i
            for(y in 42 until H) {
                val edge=r-(y-42)/2-(y*13%5)
                line(a,y,a+s*edge,y,when(y) {
                    42->0x87de9c
                    43,44->0x347d70
                    in 45..48->0x394064
                    else->night
                })
            }
            for(j in 1..10) {
                val x=a+s*(6*j+j%3)
                val h=4+(j*11%7)
                line(x,41,x+2*s,43-h,fern)
                line(x,41,x-3*s,45-h,0x61cd8c)
                ink(x+s*2,42-h,if(j%2==0)gold else bud)
            }
        }
        // Leave daylight under the crossing and a clear line above it.
        for(y in 42..46)line(67,y,156,y,when(y){42->gold;43->0xb46049;44->0x7d4244;else->plum})
        for(x in 71..154 step 16) {
            line(x,42,x,46,night)
            line(x+1,42,x+1,45,ochre)
            ink(x+3,43,sun)
            ink(x+13,43,gold)
        }
        for(i in 0..1) {
            val x=71+81*i
            val s=1-2*i
            for(j in 0..2)line(x+j,57,x+j+11*s,47,if(j==1)ochre else plum)
        }
        for(i in 0..7)line(90+i*7%26,52+i,92+i*7%26+i,52+i,if(i%3==0)0xbf6381 else 0x61557e)

        // A raised forefoot, paired hocks, a split ivory banner on the tail.
        fun leg(x:Int,y:Int,k:Int,h:Int,foot:Int,ground:Int,tone:Int) {
            for(i in -1..1) {
                line(x+i,y,k+i,h,if(i==1)tone else plum)
                line(k+i,h,foot+i,ground-1,if(i==1)tone else plum)
            }
            line(foot-1,ground,foot+2,ground,night)
        }
        leg(88,27,84,34,81,41,0x99474b)
        leg(103,27,104,35,103,41,0xb15549)
        leg(92,27,89,34,94,41,ochre)
        leg(106,27,113,32,110,37,gold)
        for(j in 0..3) {
            line(88,23+j,80,19+j,if(j<2)sun else ochre)
            line(80,19+j,75,21+j,if(j<2)gold else plum)
        }
        for(y in -5..5)for(x in -12..12)if(x*x+5*y*y<=146)
            ink(96+x,25+y,when {
                y>=4->plum
                y>=2->0x9d4446
                y>=0->0xd06945
                y== -5->sun
                else->ochre
            })
        for(i in 0..6)line(101+i,26,110+i,14,when(i){0->plum;1,2->0xb45442;6->sun;else->ochre})
        for(x in 89..101 step 4) {
            line(x,22,x+1,22,sun)
            ink(x+2,24,gold)
        }
        for(i in 0..2) {
            line(112,14+i,105,10+i,if(i==0)gold else 0x773541)
            line(116,13+i,120,10+i,if(i==0)sun else ochre)
        }
        for(i in 0..5)line(111,13+i,if(i<2)117 else 121,14+i,
            when(i){0->sun;1,2->ochre;3->0xcf6646;4->gold;else->plum})
        // The pale rim of the muzzle has a dark chin against the sun.
        line(112,18,116,20,plum)
        line(116,20,121,20,plum)
        line(115,18,119,19,sun)
        line(114,15,116,15,plum)
        line(115,16,116,16,night)
        ink(115,15,sun)
        ink(117,14,gold)
        line(120,17,121,17,night)
        line(121,17,121,18,night)
        line(113,18,108,26,plum)
        line(111,19,106,26,gold)
        ink(110,23,sun)
        ink(108,26,sun)
        for(i in 0..1) {
            val x=112+4*i
            val u=x-9+7*i
            line(x,13,u,6,gold)
            line(u,6,u-2,2,sun)
            line(u,6,u-5,5,gold)
            line(x-2,10,x-2,4,sun)
        }
        for(j in 0..1) {
            val x=161+j
            line(x,41,x,30,fern)
            line(x,38,x-6,34,0x80ec9b)
            line(x,36,x+6,31,bud)
            line(x,34,x-1,30,gold)
            ink(x,29,sun)
        }
        return p
    }
}
