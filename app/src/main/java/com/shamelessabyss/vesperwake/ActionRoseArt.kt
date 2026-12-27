// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max

/** Small originals for the action wheel. Coordinates are on a 24 px grid.
 * Both presentations share the same silhouettes, inks and one-pixel keyline. */
internal object ActionRoseArt {
    private val stamps=arrayOfNulls<Bitmap>(26)
    const val ALL=14
    const val CLOSE=15
    const val PIN=16
    const val UNPIN=17
    const val WHEEL=18

    fun icon(id:Int):Bitmap {
        val key=if(id in 21..25)21 else id
        return stamps[key] ?: paint(key).also { stamps[key]=it }
    }
    private fun paint(id:Int):Bitmap {
        val p=IntArray(24*24)
        val ink=0x201a36
        val pearl=0xffedbc
        val gold=0xfaba62
        val copper=0xb76545
        val timber=0x743e43
        val teal=0x1b697a
        val sea=0x43c4ad
        val mint=0xaeffdb
        val blue=0x416aa1
        val steel=0x88aad4
        val snow=0xe2f9ff
        val rose=0xe45266
        val berry=0x822f5b
        val violet=0x8854b2
        val lily=0xf69eda
        fun box(x:Int,y:Int,w:Int,h:Int,color:Int) {
            val l=x.coerceIn(0,24)
            val r=(x+w).coerceIn(0,24)
            for(row in max(0,y) until minOf(24,y+h))
                p.fill(color or -0x1000000,24*row+l,24*row+r)
        }
        fun bar(x:Int,y:Int,endX:Int,endY:Int,size:Int,color:Int) {
            val steps=max(abs(endX-x),abs(endY-y)).coerceAtLeast(1)
            for(i in 0..steps)box(x+(endX-x)*i/steps,y+(endY-y)*i/steps,size,size,color)
        }
        fun jewel(x:Int,y:Int,r:Int,tint:Int,light:Int) {
            for(d in -r..r)box(x-r+abs(d),y+d,2*(r-abs(d))+1,1,tint)
            box(x-1,y-r+1,2,r,light)
        }
        fun beam(x:Int,y:Int,w:Int,h:Int) {
            box(x,y,w,h,timber);box(x,y,w,h-1,copper);box(x,y,w,1,gold)
        }
        when(id) {
            0 -> { // Compass
                box(9,1,6,5,gold);box(10,2,4,3,ink)
                for(y in -8..8) {
                    val r=if(abs(y)<4)9 else if(abs(y)<6)8 else if(abs(y)<8)6 else 4
                    box(12-r,13+y,2*r,1,if(y<0)gold else copper)
                    if(abs(y)<7)box(14-r,13+y,2*r-4,1,teal)
                }
                box(6,12,12,1,sea);box(11,7,1,12,sea)
                bar(6,18,11,13,2,mint);bar(12,12,16,7,2,rose)
                bar(12,11,16,7,1,pearl);jewel(12,13,2,gold,pearl)
            }
            1 -> { // Bough
                bar(5,19,16,6,2,timber);bar(5,19,16,6,1,gold)
                box(11,3,9,5,teal);box(15,2,6,3,mint);box(13,4,6,3,sea)
                box(3,6,5,8,teal);box(2,4,4,7,sea);box(3,5,1,4,mint)
                bar(4,7,9,15,1,gold)
                box(11,14,8,5,teal);box(15,12,7,4,sea);box(17,12,4,1,mint)
                bar(9,16,19,14,1,gold);jewel(12,10,2,rose,pearl)
            }
            2 -> { // Silver pick
                bar(3,18,16,5,3,timber);bar(3,18,16,5,1,gold)
                bar(3,17,6,20,2,copper);box(3,17,2,2,pearl)
                bar(9,3,17,5,4,blue);bar(16,6,20,14,2,steel)
                bar(7,2,17,4,2,snow);bar(16,5,20,11,2,snow)
                box(6,3,4,1,steel);jewel(15,7,3,copper,gold);box(15,6,1,2,pearl)
            }
            3 -> { // Striped trading stall
                beam(4,9,2,10);beam(18,9,2,10)
                beam(3,16,18,5);box(8,18,8,2,timber);box(11,18,2,2,gold)
                for(j in 0..3)jewel(7+j*3,14,2,if(j%2==0)sea else rose,pearl)
                box(4,4,16,6,berry);box(5,3,14,2,copper)
                for(j in 0..4) {
                    val trim=if(j%2==0)rose else pearl
                    box(2+j*4,7,4,3,trim);box(3+j*4,10,2,1,trim)
                    box(4+j*3,4,3,3,if(j%2==0)0xf88c64 else gold)
                }
                box(5,3,14,1,pearl)
            }
            4 -> { // Prism fish
                bar(3,19,8,18,2,blue);bar(11,19,16,18,2,sea)
                box(10,4,6,4,teal);box(11,3,5,2,sea)
                for(i in 0..4) {
                    val reach=7-i
                    box(10-reach,11-i,reach*2,1,if(i<3)sea else teal)
                    box(10-reach,11+i,reach*2,1,if(i<2)sea else mint)
                    box(16,11-i,2+i,1,sea);box(16,11+i,2+i,1,teal)
                }
                box(6,9,2,2,ink);box(6,9,1,1,snow)
                bar(10,10,13,12,2,gold);box(8,6,6,2,mint)
                box(2,5,2,2,snow)
            }
            5 -> { // Field kit
                box(8,4,8,6,gold);box(10,6,4,3,ink)
                box(3,9,18,11,teal);box(2,8,20,6,sea);box(3,8,18,1,mint)
                box(2,13,20,1,ink)
                for(x in intArrayOf(5,16)){box(x,9,3,11,timber);box(x,12,3,3,gold)}
                box(10,11,4,5,ink);box(11,12,2,3,pearl)
                box(4,19,16,1,copper)
            }
            6,10 -> { // Cabin and paper plan
                val paper=id==10
                if(paper) {
                    box(3,3,18,18,blue);box(4,4,16,16,0x35487b)
                    for(i in 1..3) {
                        box(4+i*4,4,1,16,blue);box(4,4+i*4,16,1,blue)
                    }
                    beam(2,2,20,2);beam(2,20,20,2)
                }
                val wall=if(paper)mint else copper
                val roof=if(paper)snow else rose
                if(!paper) { box(15,4,3,6,timber);box(5,11,14,9,timber) }
                box(5,11,2,9,wall);box(17,11,2,9,wall)
                box(4,18,16,2,wall)
                bar(3,11,11,4,2,roof);bar(11,4,19,11,2,roof)
                if(!paper) {
                    bar(3,11,11,4,1,pearl);bar(11,4,19,11,1,gold)
                    box(8,12,3,4,pearl);box(13,12,3,8,ink);box(13,15,1,1,gold)
                } else {box(10,13,4,5,wall);box(11,14,2,4,blue)}
            }
            8 -> {
                for(x in intArrayOf(5,16))beam(x,3,3,19)
                for(j in 0..3)beam(7,5+j*4,10,2)
                beam(2,3,20,3);box(3,3,18,1,pearl)
                jewel(17,8,3,teal,mint)
            }
            9 -> { // Masonry and mallet
                for(j in 0..1) {
                    val split=if(j==0)9 else 14
                    val y=13+j*5
                    box(2,y,20,4,blue);box(2,y,20,1,steel)
                    box(split,y,1,4,ink);box(split-1,y,1,4,snow)
                }
                bar(12,8,6,16,3,timber);bar(12,8,6,16,1,gold)
                bar(9,2,17,8,4,copper);bar(9,2,17,8,2,gold)
                bar(7,5,10,1,2,pearl);bar(16,12,20,7,2,pearl)
            }
            11 -> {
                box(9,2,6,4,gold);box(11,3,2,2,ink)
                box(5,5,14,16,timber);box(3,11,18,8,copper)
                box(4,6,16,6,0xc16f45);box(5,5,14,2,gold);box(6,5,12,1,pearl)
                for(x in intArrayOf(6,16))box(x,7,2,13,timber)
                box(9,14,6,5,0x995554);box(9,14,6,1,gold)
                jewel(12,11,3,gold,pearl);jewel(12,11,1,teal,sea)
            }
            12 -> {
                for(x in 0..17) {
                    val fold=abs(x%12-6)
                    box(3+x,6-fold/2,1,15,if(x<6||x>=12)pearl else gold)
                    box(3+x,19-fold/2,1,1,copper)
                    box(3+x,8+(x*3%17)/4,1,3,sea)
                }
                bar(14,6,18,10,2,rose);bar(18,6,14,10,2,rose)
                box(6,14,2,2,timber);box(10,12,2,2,timber)
            }
            13 -> {
                box(4,3,15,18,violet);box(4,4,3,16,berry)
                box(8,4,10,1,lily);box(5,18,14,3,copper);box(6,18,13,2,pearl)
                box(8,17,2,5,rose);jewel(12,11,3,berry,gold)
                bar(11,14,18,4,2,pearl);bar(14,9,18,4,3,sea);box(19,2,2,5,mint)
            }
            ALL -> for(i in 0..3)jewel(7+10*(i%2),7+10*(i/2),4,if(i%3==0)sea else gold,pearl)
            CLOSE -> {bar(5,5,16,16,3,pearl);bar(16,5,5,16,3,pearl)}
            PIN,UNPIN -> {
                val lit=id==PIN
                val tint=if(lit)gold else 0x716481
                for(j in 0..9) {
                    val side=minOf(8,1+j/2)
                    box(12-side,2+j,side*2,1,tint)
                }
                for(j in 0..7)box(2+j,9+j,20-j*2,1,tint)
                for(j in 0..5) {
                    box(6-j/3,14+j,7-j,1,tint)
                    box(11+j,14+j,7-j,1,tint)
                }
                jewel(12,11,3,if(lit)pearl else 0xb8a6c7,if(lit)0xffffff else 0xc6bad9)
            }
            WHEEL -> {
                jewel(12,12,4,teal,mint)
                for(i in 0..5)jewel(12+intArrayOf(0,7,7,0,-7,-7)[i],12+intArrayOf(-8,-4,4,8,4,-4)[i],2,gold,pearl)
            }
            else -> { // Open hand for contextual verbs
                for(j in 0..3) {
                    val y=intArrayOf(6,3,4,7)[j]
                    box(6+j*4,y,3,13-y,gold);box(6+j*4,y,2,11-y,pearl)
                }
                box(6,12,15,5,gold);box(8,16,11,3,gold)
                bar(2,11,7,16,3,copper);bar(2,11,7,16,1,pearl)
                box(9,19,9,3,sea);box(9,19,9,1,mint)
            }
        }
        val face=p.copyOf()
        for(i in face.indices)if(face[i]==0 && ((i%24>0 && face[i-1]!=0) ||
                (i%24<23 && face[i+1]!=0) || (i>=24 && face[i-24]!=0) ||
                (i<552 && face[i+24]!=0))) p[i]=0xff15112b.toInt()
        return Bitmap.createBitmap(p,24,24,Bitmap.Config.ARGB_8888)
    }
}
