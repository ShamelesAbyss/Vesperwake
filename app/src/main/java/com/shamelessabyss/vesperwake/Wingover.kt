// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One already connected halberd. Rust chooses the shooter and the duration.
 * A stale field, ordinary sail or another recovery cannot start a turn. */
internal object Wingover {
    fun caught(kit:RootsPanel?,field:LeviathanScene?,bird:Nightjar?,enabled:Boolean):PatrolMember? {
        if(!enabled || kit==null || field==null || bird?.action!=2 || bird.diving ||
            kit.dead || kit.riding || kit.crouched || kit.hooked || kit.guarding!=0 ||
            !kit.worn.hasKit(15) || kit.castY!=0 || kit.castWord!=0 ||
            field.evadeDirection!=0 || field.recovery !in 1..15)return null
        val word=kit.castX
        val slot=when(kotlin.math.abs(word).toLong()-1200-field.recovery) {
            0L->0
            32L->1
            else->return null
        }
        return field.patrol(slot)?.takeIf { it.hp in 1..40 && it.species in 5..43 &&
            it.species%2==1 && it.species!=15 && it.species!=17 }
    }

    fun pose(recovery:Int):TrailPose=when(recovery) {
        in 13..15 -> TrailPose.PLUNGE
        in 10..12 -> TrailPose.STOOP
        in 7..9 -> TrailPose.SAIL_2
        in 4..6 -> TrailPose.SAIL_1
        in 1..3 -> TrailPose.SAIL_0
        else -> TrailPose.NORMAL
    }
}
