// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/**
 * A small woodcut for Discoveries. The stars and shore lights are emblems,
 * never world positions. Only the paused journal paints this plate.
 */
internal data class HomewardInk(val places:Int,val relics:Int,val hearth:Hearth) {
    enum class Hearth { CLEARING, CABIN, DAMAGED }
    companion object {
        const val WIDTH=216
        const val HEIGHT=54
        private val stars=intArrayOf(38,14, 50,8, 59,15, 71,11, 76,18, 87,12, 95,14, 103,7, 114,10)
        private val lamps=intArrayOf(49,58,65,77,85,93,104,113,121,132)
    }

    fun pixels():IntArray {
        val out=IntArray(WIDTH*HEIGHT)
        fun dot(x:Int,y:Int,ink:Int) {
            if(x in 0 until WIDTH && y in 0 until HEIGHT)out[y*WIDTH+x]=ink or (-1 shl 24)
        }
        fun band(x:Int,end:Int,y:Int,ink:Int) {
            if(y in 0 until HEIGHT && end>=x)
                out.fill(ink or (-1 shl 24),y*WIDTH+x.coerceIn(0,WIDTH),y*WIDTH+(end+1).coerceIn(0,WIDTH))
        }
        val sky=intArrayOf(0x211e45,0x342b58,0x453361,0x60416f,0x85517a,0xb7667e,0xe08c81,0xffbd87)
        val lake=intArrayOf(0x965675,0x804a70,0x633e63,0x453460,0x372d54,0x26223f)
        val dark=0x16152e
        val gold=0xffbd63
        val cream=0xffefba
        for(y in 0..35)band(0,WIDTH-1,y,sky[y*8/36])
        for(y in 36 until HEIGHT)band(0,WIDTH-1,y,lake[(y-36)/3])
        for(i in 0..42)dot((i*71+9)%WIDTH,(i*i*11+7*i+3)%21,0xb6889f)
        // A notched copper moon over the far ridge.
        for(y in -11..11)for(x in -11..11) {
            val d=x*x+y*y
            if(d<=121)dot(125+x,21+y,when {
                d>100 -> 0xe89581
                (x-2)*(x-2)+(y+2)*(y+2)<16 || (x+5)*(x+5)+(y-2)*(y-2)<6 -> 0xffc892
                else -> 0xffdf9f
            })
        }
        for(i in 0..8)if(places and (1 shl i)!=0) {
            val x=stars[2*i]
            val y=stars[2*i+1]
            for(d in -2..2)dot(x,y+d,if(abs(d)==2)0xb57791 else gold)
            band(x-1,x+1,y,cream)
        }
        for(i in 0..9) {
            val x=8+(i*37)%190
            val y=17+(i*13)%9
            band(x,x+6+i%6,y,0xf2a287)
            band(x+3,x+5,y-1,0xf2a287)
        }
        fun ridge(xs:IntArray,ys:IntArray,ink:Int,lip:Int) {
            for(i in 1 until xs.size)for(x in xs[i-1] until xs[i]) {
                val delta=(ys[i]-ys[i-1])*(x-xs[i-1])
                val y=ys[i-1]+delta/(xs[i]-xs[i-1])+if(x%7==3)1 else 0
                for(j in y..35)dot(x,j,if(j==y && delta>0)lip else ink)
            }
        }
        ridge(intArrayOf(0,24,46,58,75,89,99,116,136,151,177,201,216),
            intArrayOf(26,16,27,20,29,18,24,29,24,17,28,16,23),0x68406c,0xb56782)
        ridge(intArrayOf(0,38,57,73,93,116,129,153,195,216),
            intArrayOf(22,31,26,32,29,34,28,31,20,29),0x403463,0x80507c)
        fun fir(x:Int,foot:Int,h:Int,ink:Int,light:Int) {
            for(j in 0 until h) {
                val w=if(j<3 || j>=h-2)0 else (j*7/h+j%4-1).coerceAtLeast(0)*h/43
                val y=foot-h+j
                band(x-w,x+w,y,ink)
                if(w>0 && j%3!=1)dot(if(x>118)x-w else x+w,y,light)
            }
        }
        for(i in 0..49) {
            val x=i*4+9
            val height=5+((i*i*13+i*7)%11)
            for(y in 1 until height) {
                val branch=if(y==1)0 else (y+1)/6+y%2
                band(x-branch,x+branch,36-height+y,0x2b284e)
            }
        }
        for(y in 36 until HEIGHT) {
            val w=(y*17)%9+1
            band(125-w,125+w,y,if(y<41)0xffb077 else 0xca777e)
            for(i in 0..8) {
                val x=(y*31+i*67)%WIDTH
                band(x,x+(i+y)%8,y,lake[((y-36)/3+1).coerceAtMost(5)])
            }
        }
        for(i in lamps.indices)if(relics and (1 shl i)!=0) {
            val x=lamps[i]
            band(x-1,x+1,34,gold)
            dot(x,33,cream)
            dot(x,37,gold)
            band(x,x+1,39,0xe29277)
        }
        for(x in 0..56)for(y in (32+x/4+(x%5)/3) until HEIGHT)dot(x,y,dark)
        for(x in 135 until WIDTH)for(y in (43-(x-135)/6).coerceAtLeast(37) until HEIGHT)
            dot(x,y,if(y<42)0x362342 else dark)
        for(i in 0..4) {
            fir(5+i*9,39+i,40-i*5,dark,0xb7677c)
            fir(207-i*5,39,37-i*5,dark,0xb7677c)
        }
        fir(143,41,18,dark,0xd78077)
        if(hearth!=Hearth.CLEARING) {
            val lit=hearth==Hearth.CABIN
            for(y in 26..40) {
                band(153,179,y,dark)
                band(154,166,y,if(y%2==0)0x804357 else 0x59334b)
                band(167,178,y,if(y%2==0)0x462441 else 0x35213b)
                if(y in 31..36) {
                    band(156,159,y,if(!lit || y==33)dark else gold)
                    band(172,175,y,if(!lit || y==33)dark else 0xe77e54)
                }
                if(y>=32)band(162,165,y,dark)
                if(y in 31..36) {
                    dot(157,y,0x63344d)
                    dot(174,y,0x35213b)
                }
            }
            for(y in 17..24)band(172,174,y,dark)
            for(i in 0..11) {
                val y=17+i
                band(160-i,172+i,y,dark)
                if(!lit && i in 3..8 && i!=6)band(169,172+i,y,0x71405f)
                band(160-i,160+i,y,0x5c3149)
                dot(160-i,y,0xffaa6a)
                dot(160+i,y,0xb06065)
            }
            for(d in 0..8) {
                dot(162+d,19+d,0x804053)
                if(lit)dot(169+d,19+d,0x39243d)
            }
            band(159,161,25,if(lit)cream else dark)
            if(lit) {
                for(i in 0..4)band(172+i,174+i,15-i,0xa26687)
                dot(165,36,gold)
                band(152,164,41,0xbf6b56)
            }
        }
        for(i in 0..19) {
            val x=if(i<10)i*5 else 142+(i-10)*8
            val y=if(i<10)33+x/4 else 46-i/2
            for(d in -2..2) {
                dot(x+d,y-2+abs(d),0x2e2345)
                dot(x+d,y-1+abs(d),0x2e2345)
            }
            if(i%3==1)dot(x,y-3,0xe98279)
        }
        for(i in 0..37) {
            val x=(i*31)%WIDTH
            for(j in 0..(i%6+1))dot(x+j/3,53-j,dark)
            if(i%3==0)dot(x,51-i%6,0xffac68)
        }
        return out
    }
}
