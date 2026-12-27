// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap

/** The planner's painted cutaway. One immutable sheet for every canvas and card.
 * Four grain variants per material, with sixteen sets of connected edges. */
internal object BuildCutawayInk {
    private class Paper(val w:Int,val h:Int) {
        val pixels=IntArray(w*h)
        var x=0
        var y=0
        fun rect(l:Int,t:Int,width:Int,height:Int,color:Int) {
            val left=(l+x).coerceAtLeast(0)
            val right=(l+x+width).coerceAtMost(w)
            if(right<=left)return
            for(row in (t+y).coerceAtLeast(0) until (t+y+height).coerceAtMost(h))
                pixels.fill(color or -0x1000000,row*w+left,row*w+right)
        }
        fun finish()=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)
    }

    // Sky and pines are outside the tile layer. No inferred ground, buildings
    // or resources appear in an empty area of the observed rectangle.
    val sky:Bitmap by lazy {
        with(Paper(224,144)) {
            val shades=intArrayOf(0x171630,0x1c1d3c,0x22254c,0x2a2f5d,0x363964,
                0x45426d,0x564973,0x684e75,0x805672,0xa96471,0xd18173,0xf3ab79)
            for(i in shades.indices)rect(0,i*10,w,16,shades[i])
            for(i in 0..74) {
                val x=(i*97+4)%224
                val y=(i*i*13+i*61+7)%71
                rect(x,y,1,1,if(i%5==0)0xfad18a else 0x767597)
                if(i%17==0) {
                    rect(x-1,y,3,1,0x8888b2)
                    rect(x,y-1,1,3,0x8888b2)
                    rect(x,y,1,1,0xfaf0bc)
                }
            }
            // A warm arc cut across the cold sky, with one trailing wisp.
            val limb=intArrayOf(4,3,2,1,1,0,0,0,0,0,0,1,1,2,3,5)
            val horn=intArrayOf(7,6,5,5,4,4,4,5,5,6,7,9,12,14,13,11)
            for(i in limb.indices) {
                rect(57+limb[i],14+i,horn[i]-limb[i],1,if(i<10)0xffe1a1 else 0xffc77f)
                rect(56+limb[i],14+i,1,1,0xca866c)
            }
            rect(52,26,10,1,0x786388)
            rect(57,28,7,1,0x65577d)
            rect(74,18,1,3,0xe9b287)
            rect(73,19,3,1,0xffdf96)
            for(i in 0..12) {
                val x=i*23%217
                val y=34+i*19%39
                rect(x,y,13+i%7,1,0x605075)
                rect(x+5,y-1,6+i%6,1,0x605075)
                rect(x+11,y+2,12,1,0x53456b)
            }
            for(i in 0..112) {
                val j=(i+12)%36
                val k=(i+4)%16
                val high=55+(kotlin.math.abs(j-18)*2)+i*11%5
                val shoulder=82+kotlin.math.abs(k-8)*2+i*13%9
                rect(i*2,high,2,125-high,if(j>17)0x433d64 else 0x51446d)
                rect(i*2,shoulder,2,127-shoulder,0x342e56)
            }
            rect(0,120,224,24,0x24203a)
            for(i in 0..43) {
                val x=i*5+i*13%4
                val y=81+i*23%29
                rect(x,y,2,124-y,0x252040)
                for(j in 1..5)rect(x-j,y+j*4,2+j*2,6,0x252040)
            }
            for(i in 0..17) {
                val x=7+i*13
                val y=89+i*17%25
                rect(x-1,y,3,144-y,0x191830)
                for(j in 1..6) {
                    rect(x-j*2,y+j*5,j*4+1,4,0x191830)
                    rect(x-j*2+2,y+j*5-2,j*4-3,2,0x191830)
                }
            }
            for(i in 0..27)rect(i*41%219,112+i*29%31,1,1,if(i%2==0)0xc88b65 else 0x77616b)
            finish()
        }
    }

    val figure:Bitmap by lazy {
        with(Paper(16,24)) {
            val outline=0x17152a
            // A small hooded locator with a lantern, anchored to the foot cell.
            rect(3,2,10,10,outline);rect(5,0,6,2,outline);rect(2,5,12,6,outline)
            rect(4,2,8,8,0x207475);rect(6,1,4,1,0x84d6ba)
            rect(4,3,7,2,0x59b9ac);rect(5,5,8,5,0x224155)
            rect(7,6,6,4,0xefa96b);rect(10,6,1,2,outline);rect(9,8,4,1,0xfed9a0)
            rect(3,10,10,10,outline);rect(2,14,3,6,outline)
            rect(4,11,8,2,0xf2ac5c);rect(1,12,4,2,0xd55c52)
            rect(5,13,6,6,0x634478);rect(6,13,3,4,0xaa6f94)
            rect(5,17,7,1,0xe48252);rect(9,17,2,2,0xffe09b)
            rect(4,19,3,5,outline);rect(9,19,4,5,outline)
            rect(4,22,3,1,0xdb986c);rect(10,22,3,1,0xdb986c)
            rect(12,14,4,6,outline);rect(13,15,2,4,0xffb75d);rect(13,16,2,2,0xffed97)
            finish()
        }
    }

    val tiles:Bitmap by lazy {
        with(Paper(256,7*4*16)) {
            for(id in 1..7)for(grain in 0..3)for(mask in 0..15) {
                x=mask*16
                y=((id-1)*4+grain)*16
                val a=grain*3
                val top=mask and 1!=0
                val right=mask and 2!=0
                val base=mask and 4!=0
                val left=mask and 8!=0
                when(id) {
                    1,2 -> {
                        // Rust-red earth and a live, overhanging turf seam.
                        rect(0,0,16,16,if(grain==2)0x87505a else 0x804958)
                        rect(0,5+grain,5+a,2,0x65394c);rect(8-grain,9,8+grain,4,0x623b4c)
                        rect(2+a,11,4,3,0x9d615b);rect(3+a,11,2,1,0xcf8466)
                        rect(10-a,3,5,2,0xb0695c);rect(13-grain,14,2,1,0x4b3044)
                        if(id==1) {
                            rect(0,0,16,5,0x286060);rect(0,1,16,2,0x47a489)
                            rect(a,3,3,4,0x286060);rect(2+a,2,2,3,0x47a489)
                            rect(11-a,3,1,5,0x346c69);rect(12-a,4,2,2,0x4d9278)
                            rect(1+a,0,5,2,0x9dd68d);rect(11-a,1,3,1,0x7cb275)
                        }
                    }
                    3 -> {
                        // Staggered cleavage across blue slate.
                        rect(0,0,16,16,0x393451)
                        for(row in 0..1) {
                            val split=if((row+grain)%2==0)5 else 11
                            val v=row*8
                            rect(0,v,split,7,0x69627c);rect(split+1,v,15-split,7,0x595775)
                            rect(0,v,split-1,1,0x9690a1);rect(split+1,v+1,15-split,1,0x797b98)
                            rect(split-2,v+5,2,2,0x504965);rect(split,v,2,1,0x393451)
                            rect(split+2,v+2,1,2,0x9492a6)
                        }
                        rect(2+a,4,3,1,0x504760);rect(11-a,13,3,1,0x91859c)
                    }
                    4 -> {
                        // Open around the crystal so a real rear panel is legible.
                        rect(6,0,4,4,0x3d275a);rect(4,3,8,10,0x431f4e)
                        rect(3,5,10,6,0x7f3992);rect(5,3,6,9,0xbc61be)
                        rect(6,2,3,9,0xf397d5);rect(6,4,2,5,0xffe5b4)
                        rect(3,12,10,2,0xf3bc67);rect(5,14,6,2,0x7a3a61)
                        rect(1,4,1,3,0xfaad83);rect(14,8,1,2,0xfad986)
                    }
                    5 -> {
                        rect(0,0,16,16,0x24203b)
                        rect(0,0,6+grain,12,0x3c354e);rect(8+grain,1,7-grain,15,0x302d49)
                        rect(1,0,1,9,0x56506b);rect(10+grain,4,1,11,0x4b435f)
                        for(j in 0..4)rect(j*3,6+(j+grain)%4,4,1,0x151528)
                        rect(2,12,4,2,0x19162b);rect(3+a,2,2,2,0x403353)
                    }
                    6 -> {
                        // Back panels stay darker than the structural masonry.
                        rect(0,0,16,16,0x392638)
                        for(j in 0..2) {
                            rect(0,j*5+1,16,4,if(j==1)0x674051 else 0x573447)
                            rect(0,j*5+1,16,1,0x88505a)
                            rect((a+j)%9,j*5+2,5,1,0x482d3c)
                        }
                        rect(1,0,3,16,0x3b2536);rect(1,0,1,16,0x915461)
                        rect(2,2,1,1,0xefac71);rect(2,12,1,1,0xc67c61)
                        rect(9-a/2,9,2,1,0x996053)
                    }
                    7 -> {
                        // A top-edge footfall and open air beneath it. A
                        // brass ferrule and a little tied brace at each end.
                        rect(0,0,16,6,0x301d35)
                        rect(0,0,16,1,0xffedaf)
                        rect(0,1,16,2,0xe9a256)
                        rect(0,3,16,2,0x975054)
                        rect(2+a,2,4,1,0xffc672)
                        rect(8-grain,4,5,1,0x683349)
                        rect(15,1,1,4,0x653649)
                        for(side in 0..1){
                            if(if(side==0)!left else !right)continue
                            val end=if(side==0)1 else 12
                            for(j in 0..3)rect(end+(if(side==0)j else -j),8-j,3,2,0x4d2944)
                            rect(end,0,3,7,0x543247)
                            rect(end,0,2,6,0xffc06e)
                            rect(end,1,1,3,0xffedc8)
                            rect(end,6,2,3,0xba6753)
                        }
                        rect(6+grain,2,2,2,0x542e42)
                        rect(6+grain,2,1,1,0xffdd9b)
                    }
                }
                if(id!=4 && id!=7) {
                    if(left)rect(0,0,1,16,0x26203a)
                    if(right)rect(15,0,1,16,0x221d34)
                    if(base)rect(0,15,16,1,0x211b32)
                    if(top)rect(0,0,16,1,when(id) {
                        1->0xb5eb98;2->0xd58564;3->0xb7b6bc;5->0x59536c;else->0xac6d5e
                    })
                }
            }
            finish()
        }
    }
}
