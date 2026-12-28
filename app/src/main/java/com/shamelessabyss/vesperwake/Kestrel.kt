// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Rust owns the current, the catch, and the instant the sail closes.
 * The four frames fit one breath of wind. No simulated lift or queued animation. */
internal object Kestrel {
    fun layer(base:TrailPose,bird:Nightjar?,enabled:Boolean):TrailPose {
        if(!enabled || base.slot !in 42..45 || bird==null || bird.liftBeat<0)return base
        return TrailPose.entries[TrailPose.KESTREL_0.ordinal+bird.liftBeat/5]
    }

    // A thread of brass seeds separates from each boot. Their curve
    // leans into the bank, even when the player is aiming away from it.
    const val LIMIT=12
    fun seeds(b:LumenQuadBatch,body:TrailPose,bird:Nightjar?,sx:Float,sy:Float,u:Float,left:Boolean) {
        if(!body.kestrel || bird==null || bird.liftBeat<0 || !b.canFitScene(LIMIT+1) ||
            u !in 1f..2048f || !sx.isFinite() || !sy.isFinite())return
        val step=u/32f
        for(i in 0..3) {
            val age=(bird.liftBeat+i*5)%20
            val rear=i%2==0
            val boot=if(rear)body.heel else body.toe
            val edge=if(rear)body.heelY else body.toeY
            val side=if(rear xor left) -1 else 1
            val x=sx+step*((boot-16)*(if(left)-1 else 1)+side*(2+age/2)+bird.liftSide*age*age/52)
            val y=sy+step*(edge-20+age/3-age*age/10)
            val alpha=236-age*10
            b.rect(x-step,y,x+step,y+step,(alpha shl 24) or 0xffce66)
            b.rect(x,y-step,x+step,y,(alpha shl 24) or 0xfff8cd)
            b.rect(x+side*step,y+2*step,x+(side+1)*step,y+4*step,((alpha/2) shl 24) or 0x91e7c7)
        }
    }
}
