// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** A running leap keeps the takeoff leg extended. A walk off a ledge,
 * cold airborne load or later burst of horizontal speed is not a takeoff.
 * The motion sample never writes the Hero or buffers a button press. */
internal class Sailstep {
    private var last = -1L
    private var priorX = 0.0
    private var priorY = 0.0
    private var planted = false
    private var west = false
    private var ticks = 0
    val flying get() = ticks > 0

    fun clear() {
        last = -1L
        planted = false
        ticks = 0
    }

    fun observe(tick:Long,x:Double,y:Double,contact:Boolean,supported:Boolean,enabled:Boolean):Boolean {
        if (!enabled || tick < 0 || tick == Long.MAX_VALUE || !x.isFinite() || !y.isFinite()) {
            clear()
            return false
        }
        if (tick == last && x == priorX && y == priorY && !contact && !supported) return flying
        val dx = x - priorX
        val dy = y - priorY
        ticks = when {
            last < 0 || tick != last+1 || contact || supported || abs(dy) > .43000001 ||
                abs(dx) !in .08999999.. .12000001 -> 0
            planted && dy <= -.19999999 -> {
                west = dx < 0
                1
            }
            ticks in 1..63 && west == (dx < 0) -> ticks+1
            else -> 0
        }
        priorX = x
        priorY = y
        planted = contact && supported
        last = tick
        return flying
    }

    companion object {
        // Keep the pick head above the visor while the pitched haft
        // passes through the same painted glove in either direction.
        fun pickX(p:TrailPose)=when {
            p.sailstep -> p.handX+(p.handY-p.headY+5)/2
            // Slide the haft through the glove as the wet hood dips.
            p.rainruff -> p.handX+if(p.rainStep>=4)0 else 2
            else -> p.handX
        }
        fun pickY(p:TrailPose)=when {
            p.sailstep -> p.headY-4
            p.rainruff -> p.handY+when(p.rainStep) {
                3 -> -1
                5 -> 1
                else -> -2
            }
            p.alive -> p.handY
            else -> p.chest
        }

        fun layer(base:TrailPose,kit:RootsPanel?,enabled:Boolean):TrailPose {
            if (!enabled || base.slot !in 84..90 || kit == null || kit.dead || kit.hooked ||
                kit.riding || kit.crouched || kit.guarding != 0 || kit.ford != null ||
                kit.castWord != 0 || kit.castX != 0 || kit.castY != 0) return base
            return TrailPose.entries[TrailPose.SAILSTEP_0.ordinal+base.slot-84]
        }
    }
}
