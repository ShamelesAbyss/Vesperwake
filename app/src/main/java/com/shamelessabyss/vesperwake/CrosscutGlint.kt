// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A pearl crossing on the second cut, then two trails part over the
 * knife tips. A normal rolled critical has no crossed-stroke marker. */
internal object CrosscutGlint {
    fun draw(b:LumenQuadBatch,p:TrailPose,word:Int,x:Float,y:Float,u:Float,left:Boolean) {
        val f=p.crossStep
        if(f !in 0..4 || kotlin.math.abs(word)!=406-f || u !in 1f..2048f ||
            !x.isFinite() || !y.isFinite() || !b.canFitScene(13))return
        val q=u/32f
        val d=if(left)-1 else 1
        val off=f>=2
        val contact=if(off)TrailPose.CROSS_3 else TrailPose.CROSS_1
        val px=x+d*q*(CrosscutArt.tipX(contact,off)+.5f)
        val py=y+q*(CrosscutArt.tipY(contact,off)+.5f)
        val core=0xfffff7d8.toInt()
        if(f<=2)b.rect(px-q,py-2*q,px+q,py+2*q,core)
        for(s in -1..1 step 2)for(j in -1..1 step 2) {
            val edge=if(s==j)0xff62f6df.toInt() else 0xffff9b65.toInt()
            for(i in 0..2) {
                val reach=(1+i*2+f*2)*q
                val tx=px+s*d*reach
                val ty=py+j*reach
                val half=if(f>=3 || i==2).65f*q else 1.25f*q
                b.rect(tx-half,ty-half,tx+half,ty+half,if(i==0 && f<3)core else edge)
            }
        }
    }
}
