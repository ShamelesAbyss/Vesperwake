// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.hypot
import kotlin.math.roundToInt

/** Draw the chain that moved the Hero. Two fixed endpoints come from the
 * same field snapshot. CRD1 interior nodes are relative to the anchor. */
internal object Mooring {
    private const val MAGIC=0x43524431
    private const val LIMIT=13*1024

    fun accepts(p:IntArray,x:Int,y:Int):Boolean =
        p.size==28 && p[0]==MAGIC && p[1]==x && p[2]==y &&
            p[3] in 1536..10753 && p[4] in 1536..p[3] && p[5] in 0..256 &&
            (6..27).all { p[it] in -LIMIT..LIMIT }

    fun draw(b:LumenQuadBatch,p:IntArray?,ax:Int,ay:Int,x:Float,y:Float,
             dx:Float,dy:Float,u:Float):Boolean {
        if(p==null || !accepts(p,ax,ay) || !u.isFinite() || u<=0f ||
            !x.isFinite() || !y.isFinite() || !dx.isFinite() || !dy.isFinite() ||
            !b.canFitScene(60))return false
        val anchorX=x+dx
        val anchorY=y+dy
        val winding=p[3]>p[4]+1
        val wire=when {
            winding -> 0xff92ffe2.toInt()
            p[5]>52 -> 0xffff8858.toInt()
            else -> 0xffe6af64.toInt()
        }
        var sx=anchorX
        var sy=anchorY
        for(i in 1..12) {
            val ex=if(i==12)x else anchorX+p[i*2+4]*(u/1024f)
            val ey=if(i==12)y else anchorY+p[i*2+5]*(u/1024f)
            val count=(hypot(ex-sx,ey-sy)*6/u).roundToInt().coerceIn(1,5)
            for(j in 1..count) {
                val t=j.toFloat()/count
                val px=sx+t*(ex-sx)
                val py=sy+t*(ey-sy)
                val link=j==count
                val r=if(link)u*.098f else u*.066f
                b.rect(px-r,py-r,px+r,py+r,if(link && i%2==0)0xfffff3c4.toInt() else wire)
            }
            sx=ex
            sy=ey
        }
        return true
    }
}
