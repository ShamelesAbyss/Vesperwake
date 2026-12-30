// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** A print of one paused VEL1 reading. No tick, action or room is retained. */
internal data class GillsongInk(private val west:Boolean,
    private val zone:Int,private val feeding:Boolean,private val silk:Boolean) {
    companion object {
        const val W=216
        const val H=64
        fun from(v:Velvetdeep)=GillsongInk(v.side<0,v.zone,v.active,v.silk)
        private const val NIGHT=0x150f29
        private const val GRAPE=0x36205b
        private const val MAUVE=0x7b428e
        private const val ROSE=0xe693da
        private const val GOLD=0xffb557
        private const val CREAM=0xfff4c4
        private const val ICE=0xb1ffee
    }

    private val name get()=when(zone){1->"Dew";2->"Amber";else->"Crystal"}
    val description get()=buildString {
        append("$name fronds. The lamp stands ")
        append(if(west)"east" else "west")
        append(" of the stem. ")
        append(when {
            silk -> "Gold at the cap. Jump again to catch the silk."
            feeding -> "Pearl in hand. Focus recovers faster here."
            else -> "The keeper’s hand is dark. Stand on the ground under the gills."
        })
    }

    fun pixels():IntArray {
        val p=IntArray(W*H){NIGHT or -0x1000000}
        val shade=when(zone){1->0x235268;2->0x743852;else->0x46408f}
        val rim=when(zone){1->0x56dbbd;2->GOLD;else->0xceadff}
        fun dot(x:Int,y:Int,c:Int) {
            p[y*W+if(west)W-1-x else x]=c or -0x1000000
        }
        fun line(x:Int,y:Int,u:Int,v:Int,c:Int) {
            val n=maxOf(1,abs(u-x),abs(v-y))
            for(t in 0..n)dot(x+(u-x)*t/n,y+(v-y)*t/n,c)
        }
        fun star(x:Int,y:Int,c:Int) {
            line(x-3,y,x+3,y,c)
            line(x,y-4,x,y+4,c)
            for(i in -1..1)line(x-1,y+i,x+1,y+i,c)
            dot(x,y,CREAM)
        }
        // The distant cave steps inwards. Each pool of light meets the
        // other only at the roots, below the intact floor.
        for(x in 3..212) {
            val d=abs(x-109)
            val bottom=52-(d/23)*(d/23)
            val r=abs(x-27)
            val a=5+(x%13)*(x%13)/28+if(x%19<4)5 else 0
            line(x,4,x,54,GRAPE)
            line(x,a,x,53,shade)
            if(r<24)line(x,43-(576-r*r)/27,x,53,if(r<13)0xc76267 else 0x943f66)
            line(x,bottom,x,55,NIGHT)
            if(x%11<2)line(x,bottom-2,x,bottom,MAUVE)
        }
        for(i in 0..53)dot(6+i*43%203,11+(i*11+i*i)%33,if(i%4==0)CREAM else rim)
        // Carved whorls of the host and a fan of descending gills.
        for(i in -13..13) {
            val x=60+i
            val r=abs(i)
            for(y in 12..53)if(r<=4+(y-35)*(y-35)/47)
                dot(x+(y-29)*(y-29)/113,y,when {
                    i< -2 -> if(i%3==0)GOLD else MAUVE
                    (i+y/6)%4==0 -> GRAPE
                    else -> NIGHT
                })
        }
        for(i in 0..8) {
            val x=44+i*18
            val y=15+(i-4)*(i-4)/3
            line(61,25,x,y,NIGHT)
            line(61,24,x,y-1,MAUVE)
            val t=if(i==7 && silk)GOLD else rim
            val n=if(i==7 && silk)17 else 3+i*5%8
            line(x,y,x,y+n,t)
            dot(x,y+n,CREAM)
            if(i==7 && silk)star(x,y+n,GOLD)
        }
        for(x in 34..199) {
            val i=x-116
            val y=6+i*i/582
            val top=y+(abs(i+3)%23)/10
            line(x,top,x,y+6,NIGHT)
            line(x,top,x,y+3,if(i%19< -14)ROSE else MAUVE)
            dot(x,y+5,if(i%7==0)ICE else rim)
            if(i%9==0)dot(x,y+6,ICE)
        }
        // Heart of the Lumen. The same bank stays lit in all three prints.
        for(i in -9..9) {
            val h=9-abs(i)
            line(27+i,42-h,27+i,42+h,NIGHT)
            if(h>=2)line(27+i,44-h,27+i,40+h,GOLD)
        }
        star(27,42,CREAM)
        line(14,54,201,54,MAUVE)
        line(20,53,37,53,GOLD)
        line(69,53,179,53,if(feeding)ICE else rim)
        fun hood(x:Int,y:Int,r:Int) {
            for(i in -r..r) {
                val a=abs(i)
                val top=y-r/2+i*i/(2*r)
                val low=y+(r-a)/5
                line(x+i,top,x+i,low+1,NIGHT)
                if(top<low) {
                    line(x+i,top+1,x+i,low,if(i>r/3)MAUVE else 0xad64c0)
                    if(i in -r*2/3..0)dot(x+i,top+1,if(i< -r/3)CREAM else ROSE)
                    dot(x+i,low,if(i%3==0)rim else GRAPE)
                }
            }
        }
        for(i in 0..7) {
            val x=if(i<4)72+i*6 else 175+(i-4)*7
            val y=48-i*i%7
            line(x,y,x-1,52,GRAPE)
            line(x+1,y,x,52,rim)
            hood(x,y,3+i%4)
        }
        // The coat, raised palm and pearl. The silk catches the light
        // above the keeper's head only during the second jump window.
        for(i in -11..11) {
            val h=abs(i)
            line(119+i,34+h/4,119+i,52-h/5,NIGHT)
            if(h<10)line(119+i,40,119+i,50-h/4,if(i<0)GRAPE else 0x9d5265)
            if(h<7)dot(119+i,48-h/4,GOLD)
        }
        line(113,39,111,46,rim)
        line(114,39,112,46,ICE)
        line(126,45,137,42,NIGHT)
        line(126,44,137,41,GOLD)
        for(j in -1..1) {
            val x=118+j*4
            val y=20+abs(j)*3
            for(i in 0..2)line(x+i,30,x+i+j*6,y,if(i==1)rim else NIGHT)
            when(zone) {
                1 -> star(x+j*6+1,y,ICE)
                2 -> for(k in 0..3)line(x+j*6+k,y+k,x+j*6+k,y+4,GOLD)
                else -> for(k in -2..2)line(x+j*6+k,y+abs(k)-2,x+j*6+k,y+4,rim)
            }
        }
        hood(119,33,19)
        line(118,39,129,39,NIGHT)
        line(119,40,128,40,NIGHT)
        line(122,38,122,39,CREAM)
        line(127,37,127,39,CREAM)
        line(118,41,129,41,if(feeding)ICE else MAUVE)
        line(117,42,120,42,rim)
        if(feeding) {
            for(i in -5..5) {
                val h=5-abs(i)
                line(137+i,37-h,137+i,37+h,0x218e9b)
            }
            star(137,37,ICE)
        }
        if(silk) {
            for(i in -6..6) {
                val h=6-abs(i)
                line(122+i,26-h,122+i,26+h,0xb75d54)
            }
            star(122,26,GOLD)
            line(121,25,123,25,CREAM)
            line(122,25,122,27,CREAM)
            for(i in 0..7)dot(132+4*i,26+i*i/9,CREAM)
        }
        for(y in listOf(2,60)) {
            line(6,y,209,y,0x87506d)
            for(x in listOf(8,10,13,202,205,207))dot(x,y,GOLD)
        }
        line(3,6,3,56,MAUVE)
        line(212,6,212,56,MAUVE)
        for(x in listOf(4,211))for(y in listOf(4,58))dot(x,y,CREAM)
        return p
    }
}
