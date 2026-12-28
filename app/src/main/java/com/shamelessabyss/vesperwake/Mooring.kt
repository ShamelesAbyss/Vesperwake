// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.ceil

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
             dx:Float,dy:Float,u:Float,gripX:Float=0f,gripY:Float=0f):Boolean {
        if(p==null || !accepts(p,ax,ay) || !u.isFinite() || u<=0f ||
            !x.isFinite() || !y.isFinite() || !dx.isFinite() || !dy.isFinite() ||
            !gripX.isFinite() || !gripY.isFinite() || kotlin.math.abs(gripX)>u ||
            kotlin.math.abs(gripY)>u || !b.canFitScene(60))return false
        val anchorX=x+dx
        val anchorY=y+dy
        val winding=p[3]>p[4]+1
        val wire=when {
            winding -> 0xff92ffe2.toInt()
            p[5]>52 -> 0xffff8858.toInt()
            else -> 0xffe6af64.toInt()
        }
        val shade=when {
            winding -> 0xff247777.toInt()
            p[5]>52 -> 0xffa24039.toInt()
            else -> 0xff835033.toInt()
        }
        var sx=anchorX
        var sy=anchorY
        for(i in 1..12) {
            // The solver pins the end to the body. Ease the last links
            // into the glove so a short line does not double back through
            // the Hero. The anchor and the first eight knots stay fixed.
            val pull=when(i){9->.15625f;10->.5f;11->.84375f;12->1f;else->0f}
            val ex=(if(i==12)x else anchorX+p[i*2+4]*(u/1024f))+gripX*pull
            val ey=(if(i==12)y else anchorY+p[i*2+5]*(u/1024f))+gripY*pull
            // Span each step continuously, including the anchor. Split by
            // the minor axis so near vertical drops stay fine. The ferrule
            // closes the joint and the final one sits exactly in the hand.
            val count=ceil(minOf(abs(ex-sx),abs(ey-sy))*12f/u).toInt().coerceIn(1,4)
            var lx=sx
            var ly=sy
            val edge=maxOf(.56f,u*.027f)
            for(j in 1..count) {
                val t=j.toFloat()/count
                val px=sx+t*(ex-sx)
                val py=sy+t*(ey-sy)
                b.gradient(minOf(lx,px)-edge,minOf(ly,py)-edge,
                    maxOf(lx,px)+edge,maxOf(ly,py)+edge,wire,shade)
                lx=px
                ly=py
            }
            val radius=maxOf(.85f,if(i%2==0)u*.073f else u*.052f)
            b.gradient(ex-radius,ey-radius,ex+radius,ey+radius,
                if(i%2==0)0xfffff3c4.toInt() else wire,wire)
            sx=ex
            sy=ey
        }
        return true
    }
}
