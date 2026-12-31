// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Paint consequences already observed on this expedition. No timers,
 * damage, invulnerability, locomotion or input are advanced by the UI. */
internal object GuardMotion {
    const val QUIET=12

    // Only the Hero layer yields to a live guard. Rust still owns the
    // stroke, the held tool and the actual progress shown on the ground.
    fun takesHands(kit:RootsPanel?)=kit!=null && kit.guarding in 1..24 &&
        !kit.dead && !kit.riding && !kit.hooked && !kit.crouched && kit.castWord==0

    fun age(previous:Int,elapsed:Long,oldHp:Int,hp:Int):Int {
        if(elapsed !in 0L..8L || hp<=0 || oldHp<=0 || hp>oldHp)return QUIET
        if(hp<oldHp)return 0
        return if(previous in 0 until QUIET)(previous+elapsed.toInt()).coerceAtMost(QUIET) else QUIET
    }

    fun layer(base:TrailPose,kit:RootsPanel?,riposte:Int,hurt:Int,still:Boolean):TrailPose {
        if(!still || kit==null || kit.dead || kit.riding || kit.hooked || kit.crouched ||
            kit.castWord!=0)return base
        if(base.guard && kit.guarding in 1..24) {
            // A closed shield is not a confirmed parry. The contact
            // sequence only plays for the opening reported by LEV1.
            return when {
                riposte in 88..90 -> TrailPose.PARRY_CONTACT
                riposte in 85..87 -> TrailPose.PARRY_SWEEP
                riposte in 82..84 -> TrailPose.PARRY_RECOVER
                // Match the green rim with two half-beats, then settle
                // as it turns gold. Even sparse draws spanning the turn
                // must show the change. Never extend the Rust guard.
                kit.guarding>18 -> TrailPose.GUARD_RAISE
                kit.guarding>12 -> TrailPose.GUARD_PLANT
                else -> TrailPose.GUARD_BRACE
            }
        }
        // Accept only the six idle poses. Work, strikes, dodge, rope,
        // crouch, a fresh jump or the first step all win immediately.
        return if(hurt in 0 until QUIET && base.slot in 12..17 && kit.guarding==0)
            TrailPose.entries[TrailPose.HURT_FLINCH.ordinal+hurt/2] else base
    }

    // A pair of brass arcs come apart at the rim. Follow the front glove,
    // so the return stroke climbs with the luminous edge of the buckler.
    fun glint(b:LumenQuadBatch,body:TrailPose,riposte:Int,x:Float,y:Float,u:Float,left:Boolean) {
        if(!body.buckler || riposte !in 82..90 || !b.canFitScene(12))return
        val age=90-riposte
        val scale=u/32f
        val face=if(left)-1f else 1f
        val ox=x+face*scale*(19+body.handX)
        val oy=y+scale*(body.handY+.5f)
        val alpha=(255-21*age) shl 24
        var side=-1
        while(side<=1) {
            for(j in 0..2) {
                val dx=face*(3+age*2-j*3)
                val dy=side*(2+age+j*(age+1))
                val cx=ox+dx*scale
                val cy=oy+dy*scale
                val rim=alpha or if(j==1)0xffb747 else 0x52eace
                b.rect(cx-scale,cy-2*scale,cx+scale,cy+2*scale,rim)
                b.rect(cx-scale+face*scale,cy-scale,cx+scale+face*scale,cy+scale,alpha or 0xfff2ac)
            }
            side+=2
        }
    }
}
