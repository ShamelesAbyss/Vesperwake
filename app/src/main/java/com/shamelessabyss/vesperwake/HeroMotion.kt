// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The body is a gameplay signal. Off-duty or decorative animation can be
 * reduced without removing the planted and passing feet. No game state,
 * scheduling, JNI reads or per-draw allocations here. UI-thread only. */
internal class HeroMotion {
    val landing=LandingWitness()
    private var epoch=-1L
    private var generation=-1L
    private var presented=0L
    private var lastTick=-1L
    private var slot=-2
    private var frame=-1
    private var live=false
    private var reduced=false
    private var moving=0L
    private var previous=-1
    private var changes=0L
    private var misses=0L
    private var lastTravel=-2

    fun record(surface:Long,gen:Long,presents:Long,tick:Long,pose:Int,base:Int,
               travel:Boolean,eligible:Boolean,quiet:Boolean) {
        if(presents<=0L || tick<0)return
        if(epoch!=surface || generation!=gen || tick<lastTick || presents<presented) {
            epoch=surface
            generation=gen
            moving=0
            changes=0
            misses=0
            previous=-1
            lastTravel=-2
        }
        presented=presents
        slot=pose
        frame=base
        live=eligible
        reduced=quiet
        lastTick=tick
        landing.presented(tick,pose,eligible)
        if(pose == -2)misses++
        if(eligible && travel && pose>=-1) {
            val key=if(pose<0)1024+base else pose
            moving++
            if(previous>=0 && previous!=key)changes++
            previous=key
            lastTravel=key
        } else previous=-1
    }

    private fun title(id:Int)=when {
        id>=1024 -> "base frame "+(id-1024)
        id<0 -> "none"
        else -> TrailPose.entries.firstOrNull { it.slot==id }?.name?.lowercase()?.replace('_',' ') ?: "slot $id"
    }

    fun reading():String {
        if(lastTick<0)return "Waiting for a live Vulkan frame"
        val body=if(slot == -1)title(1024+frame) else title(slot)
        val state=when {
            !live -> "Motion paused"
            reduced -> "Essential motion"
            else -> "Full motion"
        }
        return "$state · $body\nLast ground movement · ${title(lastTravel)}"+
            "\n$changes pose changes in $moving moving submissions"+
            "\n$misses missing body draws · $presented Vulkan presents"+
            "\nSurface $epoch / $generation · tick $lastTick"
    }

    companion object {
        fun eligible(current:Boolean,tick:Long)=current && tick in 0 until Long.MAX_VALUE

        fun baseFrames(live:Boolean,reduced:Boolean,walking:Boolean,air:Boolean,working:Boolean,land:Boolean)=
            live && (!reduced || walking || air || working || land)

        fun essential(pose:TrailPose,reduced:Boolean):TrailPose {
            if(!reduced)return pose
            return when(pose.slot) {
                // No breathing, looking about, or decorative hood movement.
                in 12..17 -> TrailPose.REST
                // The four contact and passing drawings have matching
                // shoulder heights within each gait. Sample by distance.
                in 18..41 -> TrailPose.entries[pose.ordinal-(pose.slot-18)%3]
                in 128..135 -> TrailPose.entries[pose.ordinal-pose.wadeStep%2]
                TrailPose.WATER_IDLE_1.slot -> TrailPose.WATER_IDLE_0
                else -> if(pose.windrun) TrailPose.entries[pose.ordinal-pose.windStep%3] else pose
            }
        }
    }
}
