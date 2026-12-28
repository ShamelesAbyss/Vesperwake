// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** The Wire Sword turns in the cup of the hand. Each of the eight
 * prepainted cels includes the fitted cuff and knuckles, so the glove
 * remains around the grip with or without a breastplate. */
internal object SilkcutArt {
    private const val INK=0xff211933.toInt()
    private const val ROSE=0xffad5357.toInt()
    private const val GOLD=0xffffb762.toInt()
    private const val PEARL=0xfffff6cb.toInt()
    private const val SNOW=0xffedffff.toInt()
    private const val MINT=0xff79fbe0.toInt()
    private const val GLASS=0xff5099ac.toInt()
    private const val STEEL=0xff55517c.toInt()
    private const val Y=210
    private fun cell(i:Int)=290+i*64

    // Last sharpened texel from the unmirrored Hero center. Measure
    // along each blade, not the screen, so the bevel survives the lift.
    private val endsX=intArrayOf(39,47,44,40,40,39,46,37)
    private val endsY=intArrayOf(-21,-1,17,20,8,-15,-5,-22)
    fun tipX(p:TrailPose)=endsX[p.silkStep]
    fun tipY(p:TrailPose)=endsY[p.silkStep]

    fun bake(page:IntArray) {
        val w=TrailSheet.WIDTH
        for(p in TrailPose.entries) if(p.silk) {
            val i=p.silkStep
            val base=Y*w+cell(i)
            val body=TrailSheet.top(p)*w+TrailSheet.left(p)
            val arc=checkNotNull(p.arc)
            val hx=11+p.handX
            val hy=p.handY
            val dx=tipX(p)-hx
            val dy=tipY(p)-hy
            val d=dx*dx+dy*dy
            for(y in -26..21) for(x in -6..53) {
                val rx=x-hx
                val ry=y-hy
                val a=(rx*dx+ry*dy)*3400/d
                val b=(ry*dx-rx*dy)*3400/d
                val cuff=abs(x+16-arc.elbowX)<=3 && abs(y+24-arc.elbowY)<=2
                val glove=abs(rx)<=3 && abs(ry)<=2
                val metal=blade(a,b,i)
                val pigment=when {
                    glove && abs(rx)+abs(ry)<5 -> page[body+(y+24)*w+x+16]
                    metal!=0 -> metal
                    cuff -> page[body+(y+24)*w+x+16]
                    else -> 0
                }
                page[base+(y+26)*w+x+6]=pigment
            }
            // The fine loose end of the wire only catches the light
            // while the parry edge is live or a bolt really turned.
            if(i in 3..5)continue
            fun point(x:Int,y:Int,c:Int) {
                page[base+(y+26)*w+x+6]=c
            }
            fun thread(x0:Int,y0:Int,x1:Int,y1:Int) {
                val x2=tipX(p)
                val y2=tipY(p)
                for(t in 0..64) {
                    val u=64-t
                    val x=(u*u*x0+2*u*t*x1+t*t*x2+2048) shr 12
                    val y=(u*u*y0+2*u*t*y1+t*t*y2+2048) shr 12
                    if(t<10 && t%5!=0)continue
                    if(t in 36..55)point(x-1,y,if(i>=6)GOLD else GLASS)
                    point(x,y,when {
                        t>50 -> SNOW
                        i>=6 -> if(t<22)ROSE else PEARL
                        else -> if(t<22)GLASS else MINT
                    })
                }
            }
            when(i) {
                0 -> thread(15,-19,29,-29)
                1 -> thread(24,-24,47,-22)
                2 -> thread(39,-12,53,-1)
                6 -> thread(32,18,47,15)
                7 -> thread(48,6,49,-19)
            }
            if(i>=6) {
                // A split star stays on the returning point. Neither
                // flash travels independently of the paid weapon.
                val tx=tipX(p)
                val ty=tipY(p)
                for(n in -4..4) {
                    val c=if(abs(n)>2)GOLD else PEARL
                    point(tx,ty+n,c)
                    point(tx+n,ty,c)
                }
                for(x in -1..1)for(y in -1..1)point(tx+x,ty+y,SNOW)
                point(tx-3,ty-3,MINT)
                point(tx+3,ty+3,MINT)
                point(tx+5,ty-2,PEARL)
            }
        }
    }

    // Fixed-point distances in hundredths of a texel. Flared quillons,
    // wire basket, a copper pin in the fuller and a single white edge.
    private fun blade(a:Int,b:Int,i:Int):Int {
        val r=abs(b)
        val light=i<3 || i>=6
        if(a in -576..-310 && r<=minOf(173,750+a))return when {
            r>110 || a< -500 -> INK
            b<0 -> PEARL
            else -> GOLD
        }
        if(a in -400..330 && r<142)return if(r>80)INK else ROSE
        if(a in -410..365 && b>=170 && abs(b-482+a*a/640)<84)
            return if(b<426)ROSE else GOLD
        val bend=a-440-b/4
        if(r<=683 && abs(bend)<=if(r<237)186 else 121)return when {
            abs(bend)>77 && r>200 || r>593 -> INK
            r>440 || r<75 && abs(bend)<70 -> PEARL
            r<145 -> if(light)MINT else GLASS
            bend<0 -> ROSE
            else -> GOLD
        }
        if(a !in 455..3400)return 0
        val span=minOf(298,(3400-a)/4+45,275-(a-455)/32)
        if(r>span)return 0
        return when {
            a>3160 -> if(light)SNOW else PEARL
            r>=span-57 -> INK
            a<760 && r<135 -> if(a<616)ROSE else GOLD
            b>span-150 -> if(light)SNOW else PEARL
            b< -57 -> STEEL
            abs(a+2*b-1540)<105 -> PEARL
            light -> if(i>=6)PEARL else MINT
            else -> GLASS
        }
    }

    fun draw(b:LumenQuadBatch,p:TrailPose,x:Float,y:Float,scale:Float,left:Boolean) {
        val l=cell(p.silkStep)*TrailSheet.U
        val r=(cell(p.silkStep)+60)*TrailSheet.U
        val a=x-(if(left)54 else 6)*scale
        val t=y-26*scale
        b.textured(a,t,a+60*scale,t+48*scale,if(left)r else l,Y*TrailSheet.V,
            if(left)l else r,(Y+48)*TrailSheet.V,-1,
            LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    }
}
