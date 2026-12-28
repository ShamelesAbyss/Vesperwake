// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A mounted swing and a broken warning have distinct Rust receipts.
 * Only a confirmed break lights the fork on the spear. */
internal object Courser {
    fun read(kit:RootsPanel?,recovery:Int,eligible:Boolean):Int {
        if(!eligible || kit==null || kit.dead || !kit.riding || kit.crouched || kit.hooked ||
            kit.guarding!=0 || !kit.worn.hasKit(1) || recovery !in 1..10 ||
            kit.castWord!=0 || kit.castY!=0)return 0
        val x=kit.castX
        val tip=1000+recovery
        return if(x==tip || x== -tip || x==tip+20 || x== -(tip+20))x else 0
    }
    fun pose(receipt:Int):TrailPose {
        val left=(kotlin.math.abs(receipt)-1)%20
        return TrailPose.entries[TrailPose.COURSER_0.ordinal+4-left/2]
    }
    fun broke(receipt:Int)=receipt in 1001..1010 || receipt in -1010..-1001
    fun flare(b:LumenQuadBatch,p:TrailPose,sx:Float,sy:Float,u:Float,left:Boolean) {
        if(p.chargeStep !in 0..2 || !b.canFitScene(12))return
        val d=if(left)-1 else 1
        val s=u/32f
        val i=p.chargeStep
        val tip=sx+(62+p.handX)*s*d
        val edge=sy+p.handY*s
        // Two broken arcs peel away from the point, well clear of the visor.
        for(k in -1..1 step 2)for(j in 0..5) {
            val x=tip+d*(i*3-j*j*.56f)*s
            val y=edge+k*(2+i*4+j*2)*s
            val shade=when(i) {
                0->if(j<2)0xfffff6d8.toInt() else 0xffffb568.toInt()
                1->if(j<2)0xffbdfff2.toInt() else 0xbd5af2e7.toInt()
                else->0x7b88dded
            }
            b.rect(x-2*s,y-s,x+2*s,y+s,shade)
        }
    }
}
