// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** The illustration at the edge of Pause uses an already published view.
 * Never open the simulation, advance a clock or read a slot to paint a menu. */
internal object PauseBorder {
    const val W=160
    const val H=32
    private const val INK=0x1b112b
    private const val BLUE=0x3d315f
    private const val VIOLET=0x82578c
    private const val LILAC=0xd29cb2
    private const val EMBER=0xf38354
    private const val SUN=0xffd67a
    private const val STAR=0xfff6cb
    private const val DARK=0x102947
    private const val REEF=0x155265
    private const val FIR=0x209388
    private const val MINT=0x8ae7cb

    fun sealSize(d:Float,space:Float,height:Int):Int {
        if(!d.isFinite() || d<=0f || !space.isFinite())return 0
        val side=minOf(26*d,space-20*d,height-12*d).toInt()
        return if(side>=18*d)side else 0
    }

    fun sceneWidth(d:Float,space:Int,height:Int):Int {
        if(!d.isFinite() || d<=0f)return 0
        val width=minOf((160*d).toInt(),space-(30*d).toInt(),(height-(6*d).toInt())*5)
        return if(width>=100*d)width else 0
    }

    fun pixels(field:WaterRoad):IntArray {
        val p=IntArray(W*H)
        fun bar(x:Int,y:Int,w:Int,h:Int,c:Int) {
            for(row in y until y+h)p.fill(c or -0x1000000,row*W+x,row*W+x+w)
        }
        fun star(x:Int,y:Int,c:Int) {
            bar(x-1,y,3,1,c)
            bar(x,y-2,1,5,c)
            bar(x,y,1,1,STAR)
        }
        val cave=field.understory
        if(cave!=null) {
            // Preserve the same two walls, even if mining focus has flipped.
            val ink=ThimblewickInk.from(cave).pixels()
            for(y in 0 until H)for(x in 0 until 108)
                p[y*W+26+x]=ink[2*y*ThimblewickInk.W+2*x]
            star(145,16,SUN)
            star(15,16,MINT)
            return p
        }
        val region=field.regionId
        val deep=region in 9..15 || region in 21..23
        val sea=region==7 || region==8
        val frost=region==4
        val high=region in 16..20
        val house=field.house?.takeUnless { deep || high }
        for(i in 0..13)bar(11+i*37%138,3+i*i%15,1,1,if(i%2==0) LILAC else MINT)
        star(44,8,SUN)
        star(137,6,MINT)
        if(deep) {
            // Hanging roots, split crystal and a pool of reflected light.
            for(i in 0..20) {
                val x=19+i*6
                val h=2+(i*11+region)%10
                bar(x,1,6,h,BLUE)
                bar(x+1,h,3,2,VIOLET)
                bar(x+2,h+2,1,3,if(i%3==0) MINT else REEF)
            }
            for(i in 0..8) {
                val x=29+i*13
                val h=5+(i*i+region)%10
                bar(x,27-h,8,h,BLUE)
                bar(x+2,25-h,4,h,VIOLET)
                bar(x+3,24-h,2,h/2,if(region==15) EMBER else MINT)
                bar(x+2,27,4,1,REEF)
            }
            star(80,15,STAR)
        } else {
            val moon=if(house==null)87 else 51
            for(y in -7..7) {
                val radius=when(abs(y)){7->2;6->4;5->5;4,3->6;else->7}
                bar(moon-radius,11+y,2*radius+1,1,if(y<1) STAR else SUN)
            }
            bar(moon-16,11,14,1,LILAC)
            bar(moon+2,8,16,1,VIOLET)
            fun ridge(center:Int,peak:Int,half:Int,c:Int,light:Int) {
                for(i in -half..half) {
                    val y=peak+(24-peak)*abs(i)/half
                    if(y<24) {
                        bar(center+i,y,1,24-y,c)
                        if(i<0)bar(center+i,y,1,1,light)
                    }
                }
            }
            ridge(63,8,28,VIOLET,LILAC)
            ridge(109,10,33,VIOLET,LILAC)
            ridge(75,15,25,BLUE,VIOLET)
            ridge(46,14,22,BLUE,VIOLET)
            ridge(126,12,26,BLUE,VIOLET)
            if(!high) {
                fun pine(x:Int,h:Int) {
                    bar(x,25-h,2,h,INK)
                    for(i in 0..3) {
                        val radius=1+i
                        val y=25-h+i*(h-4)/4
                        bar(x-radius,y,2*radius+1,3,DARK)
                        bar(x-radius,y,radius+1,1,if(frost) STAR else FIR)
                        bar(x-radius-1,y+2,2*radius+3,1,INK)
                    }
                }
                for(i in 0..4) {
                    pine(19+i*8,7+i*i%10)
                    pine(144-i*7,6+(i+3)*7%13)
                }
                if(!sea) {
                    pine(57,18)
                    pine(67,12)
                    pine(101,15)
                    pine(109,20)
                }
                bar(17,24,128,2,DARK)
                for(i in 0..5)bar(31+i*16,27+i%2,6+i%3,1,if(i==3)SUN else FIR)
                if(house!=null) {
                    bar(70,24,33,2,INK)
                    bar(77,18,18,7,0x743d49)
                    bar(81,20,5,5,INK)
                    bar(88,20,5,4,EMBER)
                    bar(89,20,3,3,STAR)
                    for(i in 0..4) {
                        bar(75+i,18-i,22-i*2,1,if(i==4)MINT else REEF)
                        bar(75+i,18-i,2,1,FIR)
                    }
                    bar(91,11,2,5,INK)
                    if(house.roost>0) {
                        if(house.roost==2) {
                            for(i in 0..3) {
                                bar(80-i*2,10-i,4,3,if(i==3)SUN else EMBER)
                                bar(88+i*2,10-i,4,3,if(i==3)SUN else EMBER)
                                bar(80-i*2,13-i,1,1,SUN)
                                bar(91+i*2,13-i,1,1,SUN)
                            }
                        }
                        bar(82,11,8,3,EMBER)
                        bar(84,9,3,3,SUN)
                        bar(86,9,1,1,INK)
                        bar(87,10,2,1,STAR)
                    }
                    if(house.bankOffset!=0) {
                        val x=if(house.bankOffset>0)99 else 71
                        bar(x,14,1,10,0xa05c4f)
                        bar(x+1,14,5,3,if(house.bankStage==2)SUN else MINT)
                        bar(x+6,14,1,1,STAR)
                        bar(x+6,16,1,1,STAR)
                    }
                }
            } else {
                for(x in 12..140 step 16)bar(x,26+x%3,10,1,LILAC)
                star(97,5,STAR)
            }
        }
        for(i in 0..2)bar(i*6,30+i%2,W-12*i,1,if(i==1) REEF else BLUE)
        bar(76,30,8,1,SUN)
        return p
    }
}
