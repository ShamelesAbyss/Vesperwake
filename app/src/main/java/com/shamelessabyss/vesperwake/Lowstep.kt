// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.floor

/** Ground art is registered to the world grid. Each moving cel takes
 * four texels of actual travel. Holding still against a wall stays still.
 * A descending step belongs to the exact platform released in Rust. */
internal object Lowstep {
    fun layer(base:TrailPose,kit:RootsPanel?,grounded:Boolean,x:Double,dx:Double,dy:Double,
              tick:Long,enabled:Boolean):TrailPose {
        if(!enabled || kit==null || kit.dead || kit.riding || kit.hooked || kit.guarding!=0 ||
            kit.castWord!=0 || tick<0 || !x.isFinite() || !dx.isFinite() || !dy.isFinite() ||
            abs(dx)>.35 || abs(dy)>.43)return base
        if(!grounded) {
            if(kit.crouched || kit.castY!=0 || dy<=0 ||
                (base!=TrailPose.NORMAL && !(base.arcfall && base.airborne)))return base
            return when(kit.castX) {
                508,507 -> TrailPose.LOW_REST
                506,505 -> TrailPose.LOW_IN
                504,503 -> TrailPose.LOW_RELEASE
                502,501 -> TrailPose.AIR_FALL
                else -> base
            }
        }
        if(!kit.crouched || !base.low)return base
        if(abs(dx)>1e-9) {
            // Interpolated camera-space position is shared with the Hero.
            // Orient the phase before folding it so western tiles and both
            // headings use the same eight planting points.
            val along=if(dx<0)-x else x
            val step=((along-floor(along))*8).toInt().coerceIn(0,7)
            return TrailPose.entries[TrailPose.LOW_0.ordinal+step]
        }
        return when((tick%360).toInt()) {
            in 277..290, in 309..320 -> TrailPose.LOW_LISTEN
            in 291..308 -> TrailPose.LOW_RELEASE
            else -> if(tick%90 in 28L..57L)TrailPose.LOW_IN else TrailPose.LOW_REST
        }
    }
}
