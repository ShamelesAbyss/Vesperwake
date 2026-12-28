// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** The brass striking faces turn about the lead glove. Paint the ten
 * silhouettes into the existing surveyor upload once. The handle passes
 * behind both fists. A complete swing takes one critical quad per frame. */
internal object MaulArt {
    private const val INK=0xff1b1630.toInt()
    private const val BARK=0xff703551.toInt()
    private const val WOOD=0xffc56a46.toInt()
    private const val GOLD=0xffffb64f.toInt()
    private const val LIGHT=0xffffedaf.toInt()
    private const val BRONZE=0xffad533b.toInt()
    private const val IRON=0xff524575.toInt()
    private const val STEEL=0xff7a759e.toInt()
    private const val JADE=0xff49e0c3.toInt()
    private fun cellX(i:Int)=TrailSheet.MAUL_X+2+(i%4)*48
    private fun cellY(i:Int)=2+(i/4)*52

    // Tangent in hundredths of a texel. Integer sampling keeps the rim
    // and its single-pixel inlay identical across all supported ABIs.
    private val dx=intArrayOf(63,10,79,100,98,91,12,67,93,100)
    private val dy=intArrayOf(-78,-99,-62,9,21,-42,-99,-74,37,9)
    fun bake(page:IntArray) {
        for(i in 0..9) {
            val base=cellX(i)+cellY(i)*TrailSheet.WIDTH
            for(py in -29..18) for(px in -12..31) {
                val a=px*dx[i]+py*dy[i]
                val b=py*dx[i]-px*dy[i]
                page[base+(py+29)*TrailSheet.WIDTH+px+12]=metal(a,b,i)
            }
        }
    }
    private fun metal(a:Int,b:Int,i:Int):Int {
        val w=abs(b)
        val d=abs(a-1775)
        val bright=i==7 || i==8
        // Twin caps, bevelled cheeks, iron core and a diamond pin.
        if(d<=570 && w<=800 && d+w<=1230) return when {
            d>470 || w>700 || d+w>1090 -> INK
            w>605 -> if(bright) LIGHT else if(b<0) GOLD else BRONZE
            w>440 -> if(a>1850) LIGHT else GOLD
            w>325 -> INK
            d+w<=96 -> LIGHT
            d+w<=213 -> if(bright) LIGHT else JADE
            d+w<=310 -> INK
            d>345 -> if(a>1800) GOLD else BARK
            b<0 -> STEEL
            else -> IRON
        }
        if(a in 2240..2480 && w<=194)return if(a>2390 || w>106) INK else GOLD
        if(a in 905..1380 && w<=258)return when {
            w>170 || a<980 -> INK
            b<0 -> LIGHT
            else -> BRONZE
        }
        if(a in -985..-790 && w<216) return if(w>120 || a<=-930)INK else GOLD
        if(a !in -860..1200 || w>174)return 0
        if(a in -755..-450 || a in -160..140)return 0
        return when {
            w>103 -> INK
            a in 280..375 || a in 670..758 -> GOLD
            b>0 -> BARK
            else -> WOOD
        }
    }

    fun draw(b:LumenQuadBatch,p:TrailPose,x:Float,y:Float,scale:Float,left:Boolean) {
        val i=p.maulStep
        if(i !in 0..9)return
        val l=cellX(i)*TrailSheet.U
        val r=(cellX(i)+44)*TrailSheet.U
        val a=x+scale*(if(left)-43-p.handX else -1+p.handX)
        val t=y+scale*(p.handY-29)
        b.textured(a,t,a+44*scale,t+48*scale,if(left)r else l,cellY(i)*TrailSheet.V,
            if(left)l else r,(cellY(i)+48)*TrailSheet.V,-1,
            LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    }
}
