// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The sword owns the accepted heading. A live blade and a returned
 * projectile use different clips, even if another riposte was ready. */
internal object Silkcut {
    // A single LEV1 reflection can be presented repeatedly at 120 Hz.
    // Consume even a muted frame so returning from Pause stays quiet.
    class Ring {
        private var session=0L
        private var parries=0
        fun hear(sid:Long,kit:RootsPanel?,field:LeviathanScene?,live:Boolean):Boolean {
            if(sid<=0L || field==null)return false
            if(session!=sid) { session=sid;parries=0 }
            if(field.blocks<=parries)return false
            parries=field.blocks
            if(!live)return false
            val edge=stance(TrailPose.NORMAL,kit,field,true)
            return edge.silkStep in 6..7 || edge.crownStep in 6..7
        }
    }

    fun stance(base:TrailPose,kit:RootsPanel?,field:LeviathanScene?,enabled:Boolean):TrailPose {
        if(!enabled || kit==null || field==null || kit.dead || kit.riding || kit.hooked ||
            kit.crouched || kit.guarding!=0 || kit.castWord!=0 || kit.castY!=0 ||
            !kit.worn.hasKit(13) || field.evadeDirection!=0 ||
            (base!=TrailPose.NORMAL && base!=TrailPose.COIL && base!=TrailPose.LUNGE))return base
        val edge=kotlin.math.abs(kit.castX)
        val left=field.recovery
        if(edge in 1401..1409 || edge in 1501..1506) {
            val step=when {
                left in 1..9 && edge==1400+left -> when(left) {
                    9->0
                    8,7->1
                    6,5->2
                    4,3->3
                    2->4
                    else->5
                }
                left==0 && field.riposte in 85..90 && edge==1416+field.riposte ->
                    if(field.riposte>=88)6 else 7
                else->return base
            }
            return TrailPose.entries[TrailPose.CROWN_0.ordinal+step]
        }
        return when {
            left in 1..9 && edge==100+left -> when(left) {
                9 -> TrailPose.SILK_0
                8,7 -> TrailPose.SILK_1
                6,5 -> TrailPose.SILK_2
                4,3 -> TrailPose.SILK_3
                2 -> TrailPose.SILK_4
                else -> TrailPose.SILK_5
            }
            left==0 && field.riposte in 85..90 && edge==116+field.riposte ->
                if(field.riposte>=88)TrailPose.SILK_6 else TrailPose.SILK_7
            else -> base
        }
    }
}
