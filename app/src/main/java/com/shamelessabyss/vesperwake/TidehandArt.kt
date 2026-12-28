// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Baked willow cane, brass reel and pearl line guide. The field line
 * takes the very same tip texel, mirrored about the planted Hero. */
internal object TidehandArt {
    private const val INK=0xff221934.toInt()
    private const val BARK=0xff874554.toInt()
    private const val WILLOW=0xffe49b61.toInt()
    private const val GOLD=0xffffc55f.toInt()
    private const val AMBER=0xffff8650.toInt()
    private const val MINT=0xff77fadb.toInt()
    private const val PEARL=0xfffff9d9.toInt()
    private const val SEA=0xff21777f.toInt()
    private const val Y=262
    private fun cell(i:Int)=434+i*64
    // Origin of the 32×48 Hero cut in a 60×48 crop starting at (-12,-34).
    fun foreground(p:TrailPose)=(Y+10)*TrailSheet.WIDTH+cell(p.tideStep)-4

    private val endX=intArrayOf(31,18,34,39,31,29,30,32,34,29,23,31)
    private val endY=intArrayOf(-21,-31,-20,2,-18,-20,-21,-17,-9,-15,-22,-12)
    private val bendX=intArrayOf(20,10,23,27,21,20,21,23,26,22,14,23)
    private val bendY=intArrayOf(-17,-26,-9,8,-13,-15,-16,-15,-8,-16,-25,-18)
    fun tipX(p:TrailPose)=endX[p.tideStep]
    fun tipY(p:TrailPose)=endY[p.tideStep]

    fun bake(page:IntArray) {
        val w=TrailSheet.WIDTH
        for(p in TrailPose.entries) if(p.tidehand) {
            val i=p.tideStep
            val arc=checkNotNull(p.arc)
            val base=Y*w+cell(i)
            val hx=11+p.handX
            val hy=p.handY
            val bx=arc.backX-16
            val by=arc.backY-24
            val dx=hx-bx
            val dy=hy-by
            val accent=if(i>=8)AMBER else MINT
            fun point(x:Int,y:Int,c:Int) {
                // Leave both gloves on top of the wrapped grip.
                if(abs(x-hx)<=3 && abs(y-hy)<=2 || abs(x-bx)<=2 && abs(y-by)<=2)return
                page[base+(y+34)*w+x+12]=c
            }
            // Seat the butt and first ring on a straight sleeve through
            // both fists. The free half bows further under the bite.
            for(y in -16..13)for(x in -8..18) {
                val a=(x-bx)*dx+(y-by)*dy
                val b=(y-by)*dx-(x-bx)*dy
                if(a !in -38..70 || abs(b)>15)continue
                point(x,y,when {
                    a< -31 || abs(b)>9 -> INK
                    a< -21 || a in 23..34 -> GOLD
                    b<0 -> WILLOW
                    else -> BARK
                })
            }
            for(outline in 1 downTo 0)for(t in 0..64) {
                val u=64-t
                val x=(u*u*hx+2*t*u*bendX[i]+t*t*tipX(p)+2048) shr 12
                val y=(u*u*hy+2*t*u*bendY[i]+t*t*tipY(p)+2048) shr 12
                if(outline==1) {
                    point(x,y+1,INK)
                    point(x-1,y,INK)
                    if(t<39) {
                        point(x+1,y,INK)
                        point(x,y-1,INK)
                    }
                } else {
                    val ring=t in 11..13 || t in 31..33 || t in 50..51
                    point(x,y,when {
                        ring -> PEARL
                        t<25 -> WILLOW
                        t<50 -> GOLD
                        else -> accent
                    })
                    if(ring)point(x-1,y-1,if(t<25)GOLD else accent)
                }
            }
            // Brass cheek plates and visible cord wound around a hub.
            val cx=(hx+bx)/2-dy*5/8
            val cy=(hy+by)/2+dx*5/8
            for(y in -3..3)for(x in -3..3) {
                val r=x*x+y*y
                if(r>11)continue
                point(cx+x,cy+y,when {
                    r>=9 -> INK
                    r>=5 -> if(x+y<0)PEARL else GOLD
                    r>=2 -> SEA
                    r==1 -> accent
                    else -> PEARL
                })
            }
            point(cx+3,cy-1,BARK)
            point(cx+4,cy-1,GOLD)
            // Do not launch a second float or draw any free line here.
            val tx=tipX(p)
            val ty=tipY(p)
            for(y in -2..2)for(x in -2..2) {
                val d=abs(x)+abs(y)
                if(d<=2)point(tx+x,ty+y,if(d==0)PEARL else if(d==1)accent else INK)
            }
            if(i>=8) {
                point(tx,ty-3,GOLD)
                point(tx+3,ty-1,PEARL)
                point(tx+2,ty-3,AMBER)
            }
        }
    }

    fun draw(b:LumenQuadBatch,p:TrailPose,x:Float,y:Float,scale:Float,left:Boolean) {
        val start=cell(p.tideStep)
        val l=start*TrailSheet.U
        val r=(start+60)*TrailSheet.U
        val a=x-(if(left)48 else 12)*scale
        val t=y-34*scale
        b.textured(a,t,a+60*scale,t+48*scale,if(left)r else l,Y*TrailSheet.V,
            if(left)l else r,(Y+48)*TrailSheet.V,-1,
            LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    }
}
