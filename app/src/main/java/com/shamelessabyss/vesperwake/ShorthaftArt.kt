// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** The close grip leaves most of the Reed behind the leading hand.
 * Bake the socket, the two grips and the ferrule into one critical
 * surveyor quad. No new texture or per-frame rasterization. */
internal object ShorthaftArt {
    private const val INK=0xff211933.toInt()
    private const val SHADE=0xff664255.toInt()
    private const val CANE=0xffdb9564.toInt()
    private const val GOLD=0xffffc261.toInt()
    private const val LIGHT=0xfffffad5.toInt()
    private const val MINT=0xffb7f6d0.toInt()
    private const val JADE=0xff46c7ad.toInt()
    private const val ROOT=0xff326176.toInt()
    private const val X=1404
    private const val Y=158
    private fun cell(i:Int)=X+i*68+2

    // Tip texel, relative to the unmirrored body center. The leading
    // glove slides two texels down the cane on the second beat.
    private val endX=intArrayOf(26,31,29,24,21,23)
    private val endY=intArrayOf(-2,4,9,6,-5,-15)
    private val dx=intArrayOf(99,100,99,100,95,76)
    private val dy=intArrayOf(-16,0,16,10,-32,-65)
    fun tipX(p:TrailPose)=endX[p.shortStep]
    fun tipY(p:TrailPose)=endY[p.shortStep]

    fun bake(page:IntArray) {
        val w=TrailSheet.WIDTH
        for(p in TrailPose.entries) if(p.shorthaft) {
            val i=p.shortStep
            val base=Y*w+cell(i)
            val body=TrailSheet.top(p)*w+TrailSheet.left(p)
            val arc=checkNotNull(p.arc)
            for(y in -18..21) for(x in -30..33) {
                // Distance down the cane and across its bevel, in
                // hundredths of a texel. Keep both gloves above armor.
                val u=tipX(p)-x
                val v=tipY(p)-y
                val a=u*dx[i]+v*dy[i]
                val b=u*dy[i]-v*dx[i]
                val lead=x-11-p.handX
                val rear=x+16-arc.backX
                val glove=(lead in -2..3 && abs(y-p.handY)<=1) ||
                    (rear in -3..2 && abs(y+24-arc.backY)<=1) ||
                    (rear in -2..1 && abs(y+24-arc.backY)==2)
                page[base+(y+18)*w+x+30]=if(glove)page[body+(y+24)*w+x+16] else reed(a,b)
            }
        }
    }
    private fun reed(a:Int,b:Int):Int {
        if(a !in 0..5050)return 0
        val c=abs(b)
        // Hollow leaf, pale cutting edge and a stepped central ridge.
        if(a<=1120 && c<=minOf(50+a*2/5,365,1350-a))return when {
            a<165 || c<=49 -> LIGHT
            c>minOf(a*2/5,265,1240-a) -> INK
            b<0 -> MINT
            a>730 -> ROOT
            else -> JADE
        }
        if(a in 1080..1420 && c<=232)return when {
            c>165 || a>1345 -> INK
            b<0 -> LIGHT
            else -> GOLD
        }
        if(a>=4675 && c<=minOf(207,5130-a))return when {
            c>142 || a>4980 -> INK
            a<4790 -> GOLD
            else -> if(b<0)MINT else ROOT
        }
        if(a<1090 || c>155)return 0
        return when {
            c>99 -> INK
            a in 2230..2690 && (a+b)/135%2==0 -> JADE
            a in 3440..3550 || a in 4450..4550 -> GOLD
            b>0 -> SHADE
            else -> CANE
        }
    }

    fun draw(b:LumenQuadBatch,p:TrailPose,x:Float,y:Float,scale:Float,left:Boolean) {
        val l=cell(p.shortStep)*TrailSheet.U
        val r=(cell(p.shortStep)+64)*TrailSheet.U
        val a=x-(if(left)34 else 30)*scale
        val t=y-18*scale
        b.textured(a,t,a+64*scale,t+40*scale,if(left)r else l,Y*TrailSheet.V,
            if(left)l else r,(Y+40)*TrailSheet.V,-1,
            LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    }
}
