// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** A high Wire guard. All eight cels live beside the picks. The rising
 * thread stays outside the visor and only a reflection lights its crown. */
internal object CrowncutArt {
    private const val TOP=418
    private const val GOLD=0xffffb762.toInt()
    private const val LIGHT=0xfffff6cb.toInt()
    private const val SNOW=0xffedffff.toInt()
    private const val MINT=0xff79fbe0.toInt()
    private const val TEAL=0xff5099ac.toInt()
    private const val ROSE=0xffd06f79.toInt()
    private fun cell(step:Int)=1134+64*step

    // Edge tips and glove pivots share the Hero's unmirrored centre.
    private val tx=intArrayOf(36,26,15,9,24,31,25,14)
    private val ty=intArrayOf(-25,-39,-41,-39,-32,-26,-37,-37)
    fun tipX(p:TrailPose)=tx[p.crownStep]
    fun tipY(p:TrailPose)=ty[p.crownStep]

    fun bake(page:IntArray) {
        val w=TrailSheet.WIDTH
        for(p in TrailPose.entries)if(p.crown) {
            val i=p.crownStep
            val body=TrailSheet.top(p)*w+TrailSheet.left(p)
            val origin=(TOP+42)*w+cell(i)+6
            val arm=checkNotNull(p.arc)
            val gx=11+p.handX
            val gy=p.handY
            val dx=tx[i]-gx
            val dy=ty[i]-gy
            val length=dx*dx+dy*dy
            for(y in -42..5)for(x in -6..53) {
                val rx=x-gx
                val ry=y-gy
                val a=(rx*dx+ry*dy)*3400/length
                val b=(ry*dx-rx*dy)*3400/length
                val metal=SilkcutArt.blade(a,b,i)
                val glove=abs(rx)<=3 && abs(ry)<=2 && abs(rx)+abs(ry)<5
                val cuff=abs(x+16-arm.elbowX)<=3 && abs(y+24-arm.elbowY)<=2
                page[origin+y*w+x]=if(glove || cuff && metal==0)
                    page[body+(y+24)*w+x+16] else metal
            }
            if(i in 3..5)continue

            fun put(x:Int,y:Int,c:Int) { page[origin+y*w+x]=c }
            // A single quadratic curves up from outside the cut. The
            // second filament catches the last third of a turned bolt.
            fun wire(x0:Int,y0:Int,x1:Int,y1:Int) {
                for(t in 0..64) {
                    if(t<12 && t%4!=0)continue
                    val s=64-t
                    val x=(x0*s*s+2*x1*t*s+tx[i]*t*t+2048) shr 12
                    val y=(y0*s*s+2*y1*t*s+ty[i]*t*t+2048) shr 12
                    if(i>=6 && t in 29..52)put(x+1,y+1,GOLD)
                    put(x,y,when {
                        t>54 -> SNOW
                        i>=6 -> if(t<19)ROSE else LIGHT
                        t<18 -> TEAL
                        else -> MINT
                    })
                }
            }
            when(i) {
                0 -> wire(46,-4,48,-17)
                1 -> wire(45,-12,45,-33)
                2 -> wire(41,-27,34,-41)
                6 -> wire(50,-8,44,-32)
                7 -> wire(37,-28,27,-40)
            }
            if(i>=6) {
                // Short radial rays on the returning point, longer
                // on the first impact than on the following rebound.
                val x=tx[i]
                val y=ty[i]
                val span=if(i==6)7 else 5
                for(k in -span..span)put(x+k,y,if(abs(k)>3)GOLD else LIGHT)
                for(k in -4..5)put(x,y+k,if(abs(k)>2)MINT else LIGHT)
                for(d in -1..1)for(h in -1..1)put(x+d,y+h,SNOW)
                for(d in -1..1 step 2) {
                    put(x+d*3,y-3,LIGHT)
                    put(x+d*2,y-2,GOLD)
                    put(x+d*3,y+3,ROSE)
                }
            }
        }
    }

    fun draw(b:LumenQuadBatch,p:TrailPose,x:Float,y:Float,scale:Float,left:Boolean) {
        val l=cell(p.crownStep)*TrailSheet.U
        val r=l+60*TrailSheet.U
        val a=x-(if(left)54 else 6)*scale
        val t=y-42*scale
        b.textured(a,t,a+60*scale,t+48*scale,if(left)r else l,TOP*TrailSheet.V,
            if(left)l else r,(TOP+48)*TrailSheet.V,-1,
            LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    }
}
