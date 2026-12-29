// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max

/** Small originals for the action wheel. Coordinates are on a 24 px grid.
 * Both presentations share the same silhouettes, inks and one-pixel keyline. */
internal object ActionRoseArt {
    const val ALL=14
    const val CLOSE=15
    const val PIN=16
    const val UNPIN=17
    const val WHEEL=18
    // Art keys only. Slots 21 through 25 still share the open hand.
    const val CHIME=26
    const val HUNT=27
    const val ECHO=28
    const val WAX=29
    const val LAMP=30
    const val FISH=31
    const val HERB=32
    const val CENTER=33
    const val RELIC=34
    const val LIFT=35
    const val STRIKE=36
    const val ESCAPE=37
    const val DRILL=38
    const val CUT=39
    private val stamps=arrayOfNulls<Bitmap>(CUT+1)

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
            CHIME -> { // Bell with a suspended piece of sea glass
                box(10,2,4,5,gold);box(11,3,2,3,ink)
                box(8,5,8,10,copper);box(6,7,12,9,copper);box(5,13,14,4,timber)
                box(8,5,6,9,gold);box(6,7,10,8,gold);box(7,7,2,6,pearl)
                box(8,6,4,1,pearl);box(5,13,12,2,gold);box(5,15,14,1,ink)
                box(3,16,18,3,copper);box(4,16,16,2,gold);box(5,16,8,1,pearl)
                jewel(12,11,2,teal,mint);jewel(12,20,2,sea,mint)
                box(2,8,1,4,mint);box(3,6,1,2,mint);box(3,12,1,1,mint)
                box(21,8,1,4,mint);box(20,6,1,2,mint);box(20,12,1,1,mint)
            }
            HUNT -> { // Horns curl back toward the crown. Twin ember eyes under the brow.
                fun mirror(x:Int,y:Int,w:Int,h:Int,c:Int) {
                    box(x,y,w,h,c);box(24-x-w,y,w,h,c)
                }
                mirror(2,3,2,6,copper);mirror(3,7,4,4,copper);mirror(5,9,3,3,timber)
                mirror(4,2,1,2,pearl);mirror(2,4,2,3,gold);mirror(2,4,1,3,pearl)
                mirror(3,7,3,2,gold);mirror(4,9,3,1,gold)
                box(8,6,8,13,blue);box(6,9,12,8,steel);box(9,16,6,5,steel)
                mirror(7,7,3,3,snow);mirror(6,9,4,2,steel);mirror(8,10,2,1,snow)
                mirror(5,10,3,4,ink);mirror(7,11,4,4,ink);mirror(9,11,2,1,blue)
                mirror(5,11,2,2,rose);mirror(6,12,3,2,rose);mirror(8,13,3,1,rose)
                mirror(6,11,1,1,gold);mirror(6,12,2,1,pearl);mirror(8,13,2,1,gold)
                mirror(6,14,1,3,snow);mirror(7,15,2,3,steel);mirror(9,17,1,4,snow)
                box(11,15,2,4,ink);box(11,19,2,3,blue)
                jewel(12,7,3,berry,rose);box(11,5,2,3,gold);box(11,5,1,1,pearl)
            }
            ECHO,WAX -> { // Round wave flask and flat-bottomed beekeeper's flask
                val wave=id==ECHO
                val shadow=if(wave)0x2d53ac else copper
                val tint=if(wave)0x50b5ff else gold
                val light=if(wave)mint else pearl
                beam(9,2,6,4);box(10,2,2,2,pearl)
                box(9,6,6,5,blue);box(10,6,4,4,ink);box(8,5,8,2,steel);box(8,5,5,1,snow)
                if(wave) {
                    box(7,9,10,12,steel);box(5,11,14,8,steel);box(4,13,16,4,steel)
                    box(8,10,8,12,shadow);box(6,11,12,8,shadow);box(9,9,6,4,ink)
                    box(6,13,12,4,tint);box(8,16,8,3,tint);box(10,19,4,1,tint)
                    box(11,12,6,2,light);box(7,13,5,2,light);box(14,16,2,1,light)
                    box(5,12,1,4,snow);box(6,11,2,1,snow);box(10,10,1,1,snow)
                } else {
                    box(8,9,8,12,steel);box(6,11,12,11,steel);box(4,14,16,6,steel)
                    box(8,10,8,8,ink);box(6,14,12,6,shadow);box(8,13,8,8,shadow)
                    box(7,13,9,6,tint);box(9,12,6,8,tint);box(7,13,5,2,light)
                    box(5,15,1,4,snow);box(6,12,1,3,snow);box(8,10,1,2,snow)
                    jewel(13,16,3,shadow,gold);box(12,15,2,2,light)
                }
                box(18,4,3,1,light);box(19,3,1,3,light)
            }
            LAMP -> { // Brass storm lantern, violet-blue smoked glass
                box(9,2,6,6,gold);box(10,3,4,4,ink)
                box(6,8,12,12,copper);box(8,9,8,10,blue)
                box(8,6,8,3,gold);beam(4,8,16,3)
                box(6,10,1,8,gold);box(17,10,1,8,gold)
                box(9,14,6,4,rose);box(10,12,3,6,gold)
                box(12,11,1,3,pearl);box(11,14,3,4,pearl);box(11,16,2,2,snow)
                beam(4,18,16,3);box(6,18,5,1,pearl);box(7,21,10,1,copper)
                bar(2,12,3,13,1,gold);bar(20,13,21,12,1,gold)
            }
            FISH -> { // A silver runner turning toward a hooked line
                box(18,2,1,4,mint);box(17,5,3,2,rose);box(18,7,1,3,steel)
                box(15,9,3,2,snow);box(14,7,1,3,steel)
                bar(2,9,7,13,2,gold);bar(2,17,7,13,2,copper);box(3,11,2,6,gold)
                box(8,10,7,7,blue);box(7,12,11,5,steel);box(6,13,13,3,steel)
                box(9,8,4,3,teal);box(8,8,4,1,sea);box(7,11,9,2,teal)
                box(9,10,4,3,sea);box(9,10,3,1,mint);box(9,16,8,2,snow)
                box(13,12,1,4,snow);box(15,12,2,2,ink)
                box(15,12,1,1,pearl);bar(10,14,9,15,2,gold)
                box(8,20,5,1,sea);box(13,19,6,1,mint);box(19,20,3,1,sea)
            }
            HERB -> { // Three-cut sprig and a rosehip tied with twine
                bar(9,20,12,6,2,teal);bar(9,20,12,6,1,gold)
                box(3,7,4,6,teal);box(5,10,5,5,teal);box(3,7,3,4,mint)
                box(5,8,3,4,sea);box(7,11,3,3,sea);bar(4,8,10,15,1,mint)
                box(13,13,6,3,teal);box(16,10,5,4,sea);box(14,12,4,2,sea)
                bar(13,14,20,10,1,mint);box(18,10,3,1,mint)
                box(10,3,3,6,berry);box(14,2,3,6,rose);box(10,4,7,4,rose)
                box(12,6,3,4,berry);box(11,3,2,2,lily);box(14,3,2,1,pearl)
                box(8,16,6,3,copper);box(8,16,5,1,pearl);bar(13,17,16,20,1,gold)
            }
            CENTER -> { // Four inward sights and a plumb stone
                for(i in 0..3) {
                    val length=7-i*2
                    box(9+i,3+i,length,1,sea);box(9+i,20-i,length,1,mint)
                    box(3+i,9+i,1,length,mint);box(20-i,9+i,1,length,sea)
                }
                jewel(12,12,4,copper,gold);jewel(12,12,2,gold,pearl)
                box(11,11,2,2,snow)
            }
            RELIC -> { // Star amethyst in its gilt setting
                bar(3,9,10,16,3,copper);bar(18,9,11,16,3,copper)
                bar(3,8,10,15,2,gold);bar(19,8,12,15,2,gold)
                jewel(12,9,7,berry,violet);jewel(12,8,5,violet,lily)
                bar(8,8,12,4,1,snow);box(11,7,2,5,pearl);box(10,8,4,2,snow)
                beam(9,16,6,4);beam(5,19,14,3);box(7,19,6,1,pearl)
                box(4,3,1,3,pearl);box(3,4,3,1,pearl);box(19,4,2,2,gold)
            }
            LIFT -> { // A pair of wing vanes around a rising arrow
                for(i in 0..2) {
                    val y=9+i*4
                    bar(2+i*2,y,6,y+2,2,teal);bar(20-i*2,y,16,y+2,2,teal)
                    bar(2+i*2,y,7,y+1,2,mint);bar(20-i*2,y,15,y+1,2,sea)
                }
                box(10,7,4,11,copper);box(10,7,2,11,pearl)
                bar(5,8,11,2,2,gold);bar(11,2,17,8,2,gold)
                bar(5,8,11,2,1,pearl);box(11,4,2,11,gold)
                box(11,18,2,2,gold)
            }
            STRIKE -> { // Dawn edge
                bar(7,14,18,3,4,blue);bar(7,14,18,3,3,steel)
                bar(7,14,18,3,2,snow);box(19,2,3,3,snow);box(21,1,1,1,snow)
                bar(10,16,21,5,1,mint)
                bar(4,18,9,13,3,timber);bar(4,18,9,13,1,gold)
                bar(5,11,11,17,3,copper);bar(5,11,12,18,1,pearl)
                jewel(9,15,2,gold,pearl);jewel(4,20,2,copper,gold)
                box(5,3,1,6,gold);box(3,5,5,1,pearl);box(5,5,1,1,snow)
                bar(15,15,18,18,1,gold);box(18,13,3,1,pearl)
            }
            ESCAPE -> { // Lit exit, leftward sweep clear of the door
                box(10,3,8,18,copper);box(8,5,12,16,gold)
                box(10,6,8,15,blue);box(12,5,4,15,teal);box(11,7,7,14,ink)
                box(16,8,2,13,steel);box(15,10,1,11,blue);box(16,14,1,1,pearl)
                beam(7,20,15,2);box(11,3,6,1,pearl)
                box(2,11,12,4,teal);box(2,11,12,2,mint)
                bar(2,11,7,6,2,mint);bar(2,12,7,17,2,sea);box(3,11,2,2,snow)
            }
            CUT -> { // Broken strata, a descending point and flying chips.
                for(side in 0..1) {
                    val x=if(side==0)2 else 15
                    beam(x,15,7,5)
                    box(x,18,5,2,timber)
                    box(x+1,19,2,2,copper)
                    val spark=if(side==0)5 else 18
                    jewel(spark,11,1,gold,pearl)
                }
                bar(4,7,6,8,1,mint);bar(19,7,17,8,1,mint)
                box(9,2,6,10,teal);box(10,2,4,10,sea);box(10,2,2,10,mint)
                for(i in 0..5) {
                    box(6+i,11+i,12-i*2,1,teal)
                    box(6+i,10+i,6-i,1,mint)
                    box(12,10+i,6-i,1,sea)
                }
                jewel(12,20,1,gold,pearl)
            }
            DRILL -> { // Banded auger and exposed spiral
                beam(2,4,20,4);box(2,5,4,4,timber);box(18,5,4,4,timber)
                box(7,2,10,10,teal);box(8,2,8,7,sea);box(8,2,6,1,mint)
                box(10,3,4,6,ink);box(11,4,2,4,gold);beam(5,9,14,3)
                for(i in 0..2) {
                    val y=12+3*i
                    box(7+2*i,y,10-4*i,3,blue)
                    bar(6+2*i,y+2,16-2*i,y,2,steel)
                    bar(6+2*i,y+2,16-2*i,y,1,snow)
                }
                box(11,21,2,1,steel);bar(4,16,3,14,1,gold);bar(19,19,21,17,1,pearl)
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
