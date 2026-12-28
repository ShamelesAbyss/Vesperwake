// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One immutable reading of a local cave. Rust owns light, tool tier,
 * line of sight and mineral depletion. No retargeting or retained scratch. */
internal class Chandelier private constructor(private val x:Int,private val y:Int,
    val stage:Int,private val variation:Int,private val mineral:Int,
    private val dx:Int,private val dy:Int,private val phase:Int) {
    val reef get()=variation==3
    val sun get()=variation==4
    val solarHint get()=when(stage) {
        2 -> "Cut under the gold arrow for stone and crystal. To keep the lift, leave the crystal intact. Fire a Yew or Marrow bow straight down while falling over it."
        1 -> "Stand between lamp and crystal to line up a cut. Or jump over the crystal and aim a Yew or Marrow bow straight down as you fall. A fresh shot lifts you once before landing."
        else -> "Look for a crystal in the floor below the wheel. Set a Lumen two steps to one side, on the same ledge. Leave one stone between them."
    }
    companion object {
        const val PAGE=126
        fun read(p:IntArray):Chandelier? {
            if(p.size!=28 || p[3] !in 0..2 || p[7] !in 0..239)return null
            if(p[0]==0x53554e31) {
                if(p[1] !in -65536..65535 || p[2] !in -4096..4095 || p[8]!=0 ||
                    (if(p[3]==0)p[4]!=0 else p[4]!=1 && p[4]!=-1))return null
                if(p[3]==2) {
                    if(p[5]!=p[1]+p[4] || p[6]!=p[2])return null
                } else if(p[5]!=0 || p[6]!=0)return null
                return Chandelier(p[1],p[2],p[3],4,0,p[4],0,p[7])
            }
            if(p[0]!=0x43484e31 ||
                p[8] !in 0..3)return null
            if(p[3]!=2) {
                if(p[4]!=0 || p[5]!=0 || p[6]!=0)return null
                return Chandelier(p[1],p[2],p[3],p[8],0,0,0,p[7])
            }
            val dx=p[5].toLong()-p[1]
            val dy=p[6].toLong()-p[2]
            if(p[4] !in 1..3 || dx !in -4L..4L || when {
                dx==0L -> dy!= -1L && dy !in 3L..6L
                else -> dy!=2L && (dy!=1L || dx in -1L..1L)
            })return null
            return Chandelier(p[1],p[2],2,p[8],p[4],dx.toInt(),dy.toInt(),p[7])
        }
    }

    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean,glow:Boolean=false) {
        if(u !in 1f..2048f || !b.canFitScene(1))return
        val px=mx+((x+.5-cx)*u).toFloat()
        val py=my+((y-cy)*u).toFloat()
        if(sun) {
            if(!(px> -5*u && px<mx*2+5*u && py>0 && py<my*2+10*u))return
            val i=b.count*16
            b.rect(px,py,u,phase.toFloat(),0,8)
            b.floats[i+4]=stage.toFloat()
            b.floats[i+5]=dx.toFloat()
            b.floats[i+8]=if(animate)1f else 0f
            b.floats[i+15]=if(glow)11f else 10f
            return
        }
        if(!(px> -1.5f*u && px<mx*2+1.5f*u && py<my*2 && py+3*u>0))return
        val i=b.count*16
        b.rect(px,py,u,phase.toFloat(),0,8)
        b.floats[i+4]=stage.toFloat()
        b.floats[i+5]=variation.toFloat()
        b.floats[i+6]=mineral.toFloat()
        b.floats[i+8]=if(animate)1f else 0f
        b.floats[i+9]=dx.toFloat()
        b.floats[i+10]=dy.toFloat()
        b.floats[i+15]=9f
    }
}
