// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** The lower hems sit in the real kick band. Only the VEL1 receipt can light the stitch. */
internal object LoomThread {
    const val LIMIT=45

    fun draw(b:LumenQuadBatch,c:Velvetdeep,mx:Float,my:Float,cx:Double,cy:Double,u:Float,motion:Boolean) {
        // Leave one slot for the deferred grove pass, even in a tight cavern.
        if(!b.canFitScene(LIMIT+1))return
        val root=mx+((c.host+(if(c.side<0)1.0 else 0.0)-cx)*u).toFloat()
        val floor=my+((c.floor-cy)*u).toFloat()
        val top=my+((c.roof+2.32-cy)*u).toFloat()
        val px=u/24f
        val dye=when(c.zone){1->0x8cfada;2->0xacccff;else->0xffbed4}
        val glow=if(c.silk)0xffffedaa.toInt() else 0xab000000.toInt() or dye
        val shade=if(c.silk)0xc3000000.toInt() or dye else 0x51000000 or dye
        val beat=if(motion)c.phase else 0
        for(i in 0..4) {
            val spin=(beat+43*i)%240
            val h=abs(i-2)
            val x=root+c.side*(24+24*i)*px
            val y=floor-(if(c.silk)48 else 41+8*h)*px
            val drift=c.side*((abs(spin-120)-60)/28)*px
            val mid=(top+y)*.5f
            val tip=x+drift
            b.gradient(x-px*.5f,top,x+px*.5f,mid,dye,shade)
            b.rect(minOf(x,tip)-px*.5f,mid-px,maxOf(x,tip)+px*.5f,mid,shade)
            b.gradient(tip-px*.5f,mid,tip+px*.5f,y,shade,glow)
            val bead=top+px+(y-top-3*px)*spin/240f
            val knot=if(bead<mid)x else tip
            b.rect(knot-px,bead,knot+px,bead+2*px,glow)
            b.rect(tip-3*px,y-px,tip+3*px,y+px,shade)
            b.rect(tip-px,y-3*px,tip+px,y+3*px,glow)
            b.rect(tip-px*.5f,y-px*.5f,tip+px*.5f,y+px*.5f,0xfff6fffb.toInt())
        }
        if(!c.silk)return
        val x=root+c.side*72*px
        for(layer in 0..1) {
            val y=floor-(65-layer*6)*px
            for(j in -2..2) {
                val l=x+(2*j-1)*px
                val t=y+abs(j)*2*px
                b.rect(l,t,l+2*px,t+2*px,if(layer==0)glow else shade)
            }
        }
    }
}
