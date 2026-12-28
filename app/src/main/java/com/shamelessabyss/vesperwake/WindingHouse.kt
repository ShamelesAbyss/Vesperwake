// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.LightField
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Sporewood's second landing. Its local HZN1 address can precede discovery
 * of the chapel below. Nothing here reads or marks a remote chamber. */
internal object WindingHouse {
    private const val KEEP=384
    private const val LOW=56
    private const val HIGH=96
    private val teeth=intArrayOf(0x76,0xa8,0xbb,0xae,0x7f,0x4e,0x3b,0x48)

    fun draw(b:LumenQuadBatch,road:WaterRoad?,cells:IntArray,field:ByteArray?,light:LightField?,
             left:Int,top:Int,cols:Int,px:Double,py:Double,ox:Float,oy:Float,u:Float,tick:Long,budget:Int) {
        if(road==null || !road.expedition || road.session<=0 || !b.artReady || !b.canFitScene(KEEP+LOW))return
        val marks=road.landmarks
        var i=0
        while(i<marks.size && marks[i].slot!=1)i++
        val mouth=marks.getOrNull(i) ?: return
        val row=mouth.windingFloor ?: return
        if(mouth.archived || row<=mouth.y || !NightHeading.inBounds(mouth.x,row) ||
            !px.isFinite() || !py.isFinite() || abs(floor(px)-mouth.x)>4 ||
            abs((py+.72).roundToInt().toLong()-row)>3)return
        val wild=road.wild ?: return
        if(wild.size!=28 || wild[0]!=0x574c4431 || wild[14]!=0 || wild[26]==90 || wild[24] !in 0..3)return
        if(field==null || light==null || cols !in 5..96 || light.width!=cols || light.height !in 4..64 ||
            left!=light.left || top!=light.top || cells.size!=cols*light.height || field.size!=2*cells.size ||
            !ox.isFinite() || !oy.isFinite() || !u.isFinite() || u<12f)return
        val base=row-top
        val middle=mouth.x-left
        val cx=floor(px).toInt()-left
        val cy=floor(py).toInt()-top
        if(middle !in 2 until cols-2 || base !in 3 until light.height ||
            cx !in 0 until cols || cy !in 0 until light.height ||
            field[cy*cols+cx].toInt()!=0 || cells[cy*cols+cx]!=0 || light.at(left+cx,top+cy)<=0)return

        // C4 keeps the material tag on natural stone. A stale lift report
        // cannot turn the drums if a player has just removed either weight.
        val sockets=(base-3)*cols+middle
        fun paid(i:Int)=cells[i]==3 && field[i].toInt()==3
        val powered=mouth.lift && mouth.counterweights && mouth.known && mouth.restored &&
            paid(sockets-2) && paid(sockets+2)
        val fine=budget>=1600 && b.canFitScene(KEEP+HIGH)
        val phase=if(powered && mouth.ascending && tick>0)(tick%64/8).toInt() else 0
        for(side in -1..1 step 2) {
            val outer=middle+2*side
            val inner=middle+side
            val weight=sockets+2*side
            val foot=base*cols+outer
            fun visible(col:Int,rise:Int)=AmberSteps.visible(cells,field,light,cx,cy,col,base-rise)
            val seated=paid(weight)
            val grounded=cells[foot]==3 && (field[foot].toInt() and 7)==3 && visible(outer,1)
            if((!grounded && !seated) || !visible(outer,2))continue
            val empty=cells[weight]==0 && field[weight].toInt()==0
            drum(b,ox+outer*u,oy+base*u,u/16,side,grounded,seated,empty,
                empty && visible(outer,3),visible(inner,2),visible(inner,3),powered,phase,fine)
        }
    }

    // All measurements are in sixteenths from the foot of one outer column.
    // Positive x reaches outward. The two inner guides stop short of the lift.
    private fun drum(b:LumenQuadBatch,x:Float,floor:Float,p:Float,side:Int,
                     grounded:Boolean,seated:Boolean,empty:Boolean,openTop:Boolean,
                     arm:Boolean,head:Boolean,powered:Boolean,phase:Int,fine:Boolean) {
        fun bar(l:Int,y:Int,r:Int,t:Int,a:Int,z:Int=a) {
            val edge=if(side<0)16-r else l
            b.gradient(x+edge*p,floor-t*p,x+(edge+r-l)*p,floor-y*p,a,z)
        }
        val iron=0xed201830.toInt()
        val oak=0xde5e3850.toInt()
        val copper=0xf3be6442.toInt()
        val brass=0xffffc968.toInt()
        val patina=0xf0427574.toInt()
        val milk=0xfff8efc1.toInt()
        val mint=0xff88ffda.toInt()
        val flame=if(powered)mint else if(seated)milk else copper
        if(grounded) {
            // Winding post, return rope and a shelf of purple fungus.
            bar(1,0,15,4,oak,iron)
            bar(2,3,14,4,patina)
            bar(4,4,8,16,oak,iron)
            bar(5,5,6,16,copper,oak)
            bar(10,4,12,16,iron)
            bar(10,5,11,16,flame,oak)
            bar(12,4,14,9,0xffc285a1.toInt(),oak)
            bar(10,8,16,11,0xffc982ca.toInt(),0xff70417a.toInt())
            if(fine) {
                bar(11,11,15,12,0xffffb7ce.toInt())
                bar(13,10,14,11,milk)
                bar(3,2,6,3,copper)
                bar(4,12,8,14,patina,iron)
                bar(2,4,3,7,0xffeeb4d1.toInt(),oak)
                bar(0,6,5,8,0xffae74b8.toInt(),oak)
                bar(1,8,4,9,0xffdd97c9.toInt())
                bar(14,6,16,7,0xff9d62b0.toInt(),oak)
            }
        }
        // Two nested stepped rims and a recessed spindle. Keep the clutch
        // visible with motion disabled. Only a live ascent turns the tooth.
        bar(1,18,15,27,iron)
        bar(4,16,12,29,iron)
        bar(2,19,14,26,brass,copper)
        bar(5,17,11,28,brass,oak)
        bar(5,19,11,26,iron,patina)
        bar(6,21,10,24,flame,oak)
        bar(7,22,9,23,milk)
        if(fine) {
            bar(3,26,5,28,copper,oak)
            bar(11,26,13,28,copper,oak)
            bar(3,17,5,19,oak,iron)
            bar(11,17,13,19,oak,iron)
            val tooth=teeth[phase]
            val l=tooth ushr 4
            val y=11+(tooth and 15)
            bar(l,y,l+2,y+2,if(powered)mint else brass)
            bar(7,24,9,26,patina)
        }
        // From the middle tile the hero's ordinary light reaches exactly
        // the course BELOW the sockets. Put both lower lips in that course.
        if(empty) {
            bar(0,30,16,32,brass)
            bar(0,27,2,32,milk,copper)
            bar(14,27,16,32,milk,copper)
            if(openTop) {
                bar(0,32,2,35,brass,copper)
                bar(14,32,16,35,brass,copper)
                bar(0,47,4,48,brass)
                bar(12,47,16,48,brass)
            }
        } else if(seated) {
            bar(3,28,13,32,iron,patina)
            bar(5,30,11,32,flame,copper)
        }
        if(!arm)return
        bar(-8,18,0,21,oak,iron)
        bar(-7,20,0,21,copper)
        bar(-7,21,-4,32,patina,iron)
        bar(-6,22,-5,32,flame)
        if(fine) {
            bar(-8,22,-3,24,brass,oak)
            bar(-6,25,-5,27,milk)
            bar(-7,18,-4,19,patina)
        }
        if(!head)return
        bar(-7,32,-4,39,oak,iron)
        if(powered) {
            // A rising mint arrow beside the clear central column.
            val y=33+phase
            bar(-11,y,-8,y+3,mint,patina)
            bar(-3,y,0,y+3,mint,patina)
            bar(-9,y+2,-6,y+5,mint)
            bar(-5,y+2,-2,y+5,mint)
            bar(-7,y+4,-4,y+7,milk,mint)
        } else if(fine) {
            bar(-8,36,-3,38,copper,oak)
            bar(-7,38,-4,39,brass)
        }
    }
}
