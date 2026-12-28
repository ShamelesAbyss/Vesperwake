// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Right-facing center of the luminous stone in each cropped Foundry
 * staff cel. The smaller fallback crescent stays upright at the glove. */
internal object StaffJewel {
    private val tipX=intArrayOf(22,22,19,11,6,2)
    private val tipY=intArrayOf(-13,-16,-18,-23,-24,-25)

    fun x(pose:TrailPose,foundry:Boolean)=11.5f+pose.handX+
        if(foundry)tipX[pose.spellStep-6] else 1
    fun y(pose:TrailPose,foundry:Boolean)=.5f+pose.handY+
        if(foundry)tipY[pose.spellStep-6] else -25
}

/** A glint pinned to the paid counter's Bell Staff. The two halves of a
 * gilt eye open around the jewel and break into flecks as the arm rises.
 * No shot, target or contact is simulated by this pass. */
internal object NeedleArt {
    fun draw(b:LumenQuadBatch,pose:TrailPose,x:Float,y:Float,u:Float,left:Boolean) {
        val i=pose.spellStep-6
        if(i !in 0..5 || u !in 1f..2048f || !x.isFinite() || !y.isFinite())return
        val count=when(i){ 5->6; 4->10; 3->12; else->16 }
        if(!b.canFitScene(count))return
        val q=u/32f
        val d=if(left)-1 else 1
        val cx=x+d*q*StaffJewel.x(pose,b.artReady)
        val cy=y+q*StaffJewel.y(pose,b.artReady)
        // A one-pixel point is centered *on* the jewel texel. Reflect
        // both edges of each run, including asymmetric tips.
        fun run(first:Int,row:Int,width:Int,height:Int,color:Int) {
            val l=cx+q*(if(left).5f-first-width else first-.5f)
            val t=cy+q*(row-.5f)
            b.rect(l,t,l+width*q,t+height*q,color)
        }
        val a=(255-8*i-6*i*i) shl 24
        val core=a or 0xfffbd4
        val gilt=a or 0xffb349
        val ice=a or 0x6fffe6
        val rose=a or 0xf57680
        if(i<3) {
            // Flash, extension and return. The central spine never
            // detaches from the grip, even on the widest exposure.
            val reach=when(i){0->15;1->21;else->13}
            run(-4,-2,reach-2,5,((86-i*16) shl 24) or 0xea5397)
            run(-3,-1,reach-1,3,gilt)
            run(-6,0,reach+7,1,core)
            run(-1,-4,3,9,ice)
            run(0,-6,1,13,core)
            run(-2,-2,5,5,ice)
            run(-2,-1,5,3,core)
            run(0,0,1,1,0xffffffff.toInt())
            val rise=4+2*i
            for(side in -1..1 step 2) {
                run(-5-i,side*(rise-1)-1,2,3,rose)
                run(-3-i,side*rise,5,1,gilt)
                run(2-i,side*(rise-1),3,1,core)
                run(6+i,side*(rise-2),3,1,gilt)
            }
        } else {
            // Only the tiny cross survives the last recovery cel.
            val r=6-i
            run(-r,0,3*r+1,1,core)
            run(0,-r,1,2*r+1,ice)
            if(i==3) {
                run(-1,-1,3,3,core)
                run(8,0,3,1,gilt)
            }
            for(side in -1..1 step 2) {
                run(2*i-4,side*(i+4)-1,1,2,gilt)
                run(3*i,side*(i+1),r,1,core)
                if(i<5) {
                    run(-i-3,side*(i+2),2,2,rose)
                    run(2*i-5,side*(i+4),3,1,ice)
                }
            }
        }
    }
}
