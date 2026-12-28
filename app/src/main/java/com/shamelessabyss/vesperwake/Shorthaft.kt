// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A shortened grip for an actual broken windup. The signed witness is
 * only meaningful while the projectile channel is vacant. LEV1 and RRT1
 * must agree on the same tick. No local attack or recovery timer. */
internal object Shorthaft {
    fun stance(base:TrailPose,armed:Boolean,grounded:Boolean,animate:Boolean,
               field:LeviathanScene?,kit:RootsPanel?):TrailPose {
        if(!armed || !grounded || !animate || kit==null || field==null ||
            kit.dead || kit.riding || kit.crouched || kit.hooked || kit.guarding!=0 ||
            kit.castWord!=0 || kit.castY!=0 || !kit.worn.hasKit(1) ||
            field.evadeDirection!=0 || field.riposte!=0 || field.recovery !in 1..10 ||
            (kit.castX!=field.recovery && kit.castX!= -field.recovery))return base
        if(base!=TrailPose.NORMAL && base!=TrailPose.LUNGE && base!=TrailPose.COIL)return base
        return when(field.recovery) {
            10 -> TrailPose.SHORT_0
            8,9 -> TrailPose.SHORT_1
            6,7 -> TrailPose.SHORT_2
            4,5 -> TrailPose.SHORT_3
            2,3 -> TrailPose.SHORT_4
            else -> TrailPose.SHORT_5
        }
    }

    // A hooked pair of split copper sparks. Follow the same texel centers
    // as the mirrored in-hand crop. Keep the last three frames clean.
    fun sparks(b:LumenQuadBatch,p:TrailPose,x:Float,y:Float,u:Float,left:Boolean) {
        if(p.shortStep !in 0..2 || u !in 1f..2048f || !x.isFinite() || !y.isFinite() ||
            !b.canFitScene(if(p.shortStep==0)10 else 8))return
        val q=u/32f
        val d=if(left)-1 else 1
        val px=x+d*(ShorthaftArt.tipX(p)+.5f)*q
        val py=y+(ShorthaftArt.tipY(p)+.5f)*q
        val f=p.shortStep
        val gold=0xffffb367.toInt()
        val pearl=0xfffff6cd.toInt()
        if(f==0){
            b.rect(px-4*q,py-q,px+4*q,py+q,gold)
            b.rect(px-q,py-4*q,px+q,py+4*q,pearl)
        }
        for(side in -1..1 step 2){
            val a=px+d*q*(2+3*f)
            val h=py+side*q*(2+4*f)
            for(i in 0..2){
                val tx=a+d*q*(1-i)
                val ty=h+side*i*q
                b.rect(tx-q,ty-q,tx+q,ty+q,if(i==1)pearl else gold)
            }
            val tx=a+d*q*(5+f)
            b.rect(tx-q*.5f,h,tx+q*.5f,h+q,pearl)
        }
    }
}
