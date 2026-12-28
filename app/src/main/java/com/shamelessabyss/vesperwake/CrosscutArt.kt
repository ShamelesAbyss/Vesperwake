// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Both knives, fingers and loose sleeves share one critical quad. The
 * cold edge stays in the near hand even as it folds behind the warm one. */
internal object CrosscutArt {
    private const val INK=0xff241a38.toInt()
    private const val INDIGO=0xff4d4b79.toInt()
    private const val WINE=0xff933954.toInt()
    private const val JADE=0xff43ccbb.toInt()
    private const val CORAL=0xffff7767.toInt()
    private const val GOLD=0xffffbf64.toInt()
    private const val MOON=0xffc4fffb.toInt()
    private const val SUN=0xffffebad.toInt()
    private const val WHITE=0xffffffee.toInt()
    private const val Y=210
    private fun cell(i:Int)=1018+i*76
    // The weapon crop starts at (-34,-28) from center, the Hero at
    // (-16,-24). TrailSheet paints the actual dyed sleeves into both.
    fun foreground(p:TrailPose)=(Y+4)*TrailSheet.WIDTH+cell(p.crossStep)+18

    private val nearX=intArrayOf(22,32,-5,-23,28,28)
    private val nearY=intArrayOf(-9,2,-27,17,14,-8)
    private val farX=intArrayOf(-25,-8,9,32,23,-26)
    private val farY=intArrayOf(-17,-27,-27,-3,-23,-11)
    fun tipX(p:TrailPose,offhand:Boolean=false)=(if(offhand)farX else nearX)[p.crossStep]
    fun tipY(p:TrailPose,offhand:Boolean=false)=(if(offhand)farY else nearY)[p.crossStep]

    fun bake(page:IntArray) {
        val w=TrailSheet.WIDTH
        for(p in TrailPose.entries) if(p.crosscut) {
            val arc=checkNotNull(p.arc)
            val step=p.crossStep
            val center=foreground(p)+24*w+16
            fun point(x:Int,y:Int,c:Int) {
                page[center+y*w+x]=c
            }
            // A short ribbon on each passing point. Keep the paired
            // profiles clear during the wind, crossing and fold.
            if(step==1 || step==3) {
                val warm=step==3
                val tx=tipX(p,warm)
                val ty=tipY(p,warm)
                for(t in 0..32) {
                    val u=32-t
                    val x=tx-(u*u*19+512)/1024
                    val y=ty-(u*(32+t)*21+512)/1024
                    if(t>6 || t%3==0)point(x,y,when {
                        t>22 -> WHITE
                        warm -> if(t<12)CORAL else SUN
                        else -> if(t<12)JADE else MOON
                    })
                    if(t in 12..25)point(x-1,y,if(warm)GOLD else JADE)
                }
            }
            fun knife(warm:Boolean) {
                val cx=if(warm)arc.backX-16 else 11+p.handX
                val cy=if(warm)arc.backY-24 else p.handY
                val dx=tipX(p,warm)-cx
                val dy=tipY(p,warm)-cy
                val d=dx*dx+dy*dy
                for(y in -28..19)for(x in -34..37) {
                    val rx=x-cx
                    val ry=y-cy
                    if(abs(rx)<=3 && abs(ry)<=2)continue
                    val a=(rx*dx+ry*dy)*2000/d
                    val b=(ry*dx-rx*dy)*2000/d
                    val c=metal(a,if(warm)-b else b,warm)
                    if(c!=0)point(x,y,c)
                }
            }
            knife(true)
            knife(false)
            if(step==2) {
                // Contact between the two blades, just above the hood.
                for(i in -3..3) {
                    point(2+i,-22,if(abs(i)==3)GOLD else WHITE)
                    point(2,-22+i,if(abs(i)==3)GOLD else WHITE)
                }
            }
        }
    }

    // Distances along the tang and normal to the cutting edge, in
    // hundredths of a texel. A hook on each quillon faces its twin.
    private fun metal(a:Int,b:Int,warm:Boolean):Int {
        val r=abs(b)
        val light=if(warm)SUN else MOON
        val edge=if(warm)CORAL else JADE
        val shade=if(warm)WINE else INDIGO
        if(a in -468..285 && r<=if(a< -286)161 else 103)return when {
            a< -385 || r>116 -> INK
            a< -286 -> GOLD
            else -> shade
        }
        if(r<488 && abs(a-395+b/4)<=130)return when {
            r>403 -> INK
            r<86 -> light
            r<185 -> edge
            a+b/4<342 -> shade
            else -> GOLD
        }
        if(a !in 440..2000)return 0
        val width=minOf(291,(2000-a)/3+53,191+(a-440)/4)
        if(r>width)return 0
        return when {
            a>1840 -> WHITE
            r>width-65 -> INK
            b>width-160 -> light
            a<703 && r<76 -> GOLD
            b< -62 -> shade
            abs(a+b-1260)<85 -> WHITE
            else -> edge
        }
    }

    fun draw(b:LumenQuadBatch,p:TrailPose,x:Float,y:Float,scale:Float,left:Boolean) {
        val start=cell(p.crossStep)
        val l=start*TrailSheet.U
        val r=(start+72)*TrailSheet.U
        val a=x-(if(left)38 else 34)*scale
        val t=y-28*scale
        b.textured(a,t,a+72*scale,t+48*scale,if(left)r else l,Y*TrailSheet.V,
            if(left)l else r,(Y+48)*TrailSheet.V,-1,
            LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    }
}
