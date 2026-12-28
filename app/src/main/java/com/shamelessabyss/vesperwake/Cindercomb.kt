// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** One worked iron alcove. CMB1 alone supplies the address, cut and heat.
 * Project the same small drawing into either wall without covering the Hero. */
internal class Cindercomb private constructor(val x:Int,val y:Int,val side:Int,val stage:Int,
    private val phase:Int) {
    companion object {
        const val BUDGET=24
        private const val HONEY=0xffffb54f.toInt()
        private const val FIRE=0xffee5b38.toInt()
        private const val WAX=0xfffff4b2.toInt()
        private const val VERDIGRIS=0xff69dbcd.toInt()
        private const val COPPER=0xffb35b48.toInt()
        private const val INK=0xff421f39.toInt()
        fun read(p:IntArray):Cindercomb? {
            if(p.size!=28 || p[0]!=0x43484e31 || p[7] !in 0..239 || p[10]!=0x434d4231 ||
                p[11] !in -65536..65535 || p[12] !in -4096..4095 ||
                p[13]!=1 && p[13]!= -1 || p[14] !in 1..4)return null
            return Cindercomb(p[11],p[12],p[13],p[14],p[7])
        }
    }

    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean) {
        if(!b.canFitScene(BUDGET) || u !in 1f..2048f || !mx.isFinite() || !my.isFinite() ||
            mx<=0 || my<=0)return
        val px=mx+((x+.5-cx)*u).toFloat()
        val py=my+((y+.5-cy)*u).toFloat()
        val width=2*mx
        val height=2*my
        if(!(px> -1.5f*u && px<width+1.5f*u && py> -u && py<height+1.5f*u))return
        val s=u/32
        val t=if(animate)phase else 0
        val lit=stage>=3
        val hot=if(stage==4 || t%60 in 20..39)WAX else HONEY
        fun cut(dx:Int,dy:Int,w:Int,h:Int,a:Int,z:Int=a) {
            val l=if(side>0)dx else -dx-w
            val left=maxOf(px+l*s,0f)
            val top=maxOf(py+dy*s,0f)
            val right=minOf(px+(l+w)*s,width)
            val bottom=minOf(py+(dy+h)*s,height)
            if(left<right && top<bottom)b.gradient(left,top,right,bottom,a,z)
        }

        // Split reflections along the two existing iron lips.
        cut(-44,16,23,3,if(lit)FIRE else COPPER,INK)
        cut(-37,16,13,1,if(lit)hot else HONEY)
        cut(-19,16,32,4,if(lit)HONEY else COPPER,INK)
        cut(-12,16,14,2,if(lit)WAX else VERDIGRIS,if(lit)FIRE else COPPER)

        if(stage==1) {
            // A fissure and two shards point into the last cut.
            cut(-10,-8,4,5,INK)
            cut(-8,-5,4,5,INK)
            cut(-5,-2,7,4,INK)
            cut(-3,1,4,7,INK)
            cut(-10,-9,2,5,VERDIGRIS)
            cut(-8,-5,3,2,WAX)
            cut(-5,-3,3,3,VERDIGRIS)
            cut(-3,0,2,5,HONEY)
            cut(3,-6,3,4,hot,COPPER)
            cut(0,-3,4,2,WAX)
        } else {
            // The four pairs of bevels close around the actual Lumen.
            // Keep the middle open for the atlas and the placement cursor.
            val top=if(lit)hot else VERDIGRIS
            val foot=if(lit)FIRE else 0xff38688a.toInt()
            for(i in 0..1) {
                cut(if(i==0)-14 else 11,-7,3,14,top,foot)
                cut(if(i==0)-11 else 7,-11,4,5,top,if(lit)HONEY else foot)
                cut(if(i==0)-11 else 7,6,4,5,top,foot)
                cut(if(i==0)-7 else if(lit)0 else 4,-13,if(lit)7 else 3,3,WAX,top)
            }
            if(lit) {
                cut(-7,10,14,3,HONEY,FIRE)
                cut(-4,13,8,3,FIRE,COPPER)
            } else {
                cut(-7,10,3,3,WAX,VERDIGRIS)
                cut(4,10,3,3,WAX,VERDIGRIS)
            }
        }

        // Two offset triangular flights divide the 240-tick loop exactly.
        fun mite(q:Int,row:Int,dir:Int) {
            val dx= -31+(abs(q%80-40)-20)/3
            val dy=row+(abs(q%48-24)-12)/3
            val wing=if(q%12<6)2 else 0
            cut(dx-5,dy-3,10,8,0x28ffae41,0x6deb4c3f)
            cut(dx-4,dy-1,8,4,if(lit)HONEY else FIRE,INK)
            cut(dx-3,dy-3-wing,2,3+wing,HONEY,COPPER)
            cut(dx+1,dy-3-wing,2,3+wing,if(lit)WAX else VERDIGRIS,COPPER)
            cut(dx+2*dir-1,dy-1,2,2,WAX)
        }
        mite(t,2,1)
        if(stage==4) {
            // A stepped anvil replaces the upper mite only at a ready bench.
            cut(-41,-28,18,3,WAX,HONEY)
            cut(-38,-25,14,3,HONEY,FIRE)
            cut(-35,-22,8,4,FIRE,COPPER)
            cut(-37,-18,12,2,HONEY,FIRE)
            cut(-39,-16,16,2,FIRE,COPPER)
        } else if(lit)mite(t+37,-22,-1)
        else {
            cut(-16,-18,4,12,COPPER,INK)
            cut(-16,-18,2,8,HONEY,COPPER)
            cut(-11,-19,8,2,COPPER,INK)
            cut(-19,-20,3,3,HONEY,COPPER)
            cut(-18,-22,2,2,hot)
        }
    }
}
