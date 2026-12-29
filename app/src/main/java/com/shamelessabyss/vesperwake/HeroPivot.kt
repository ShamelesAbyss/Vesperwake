// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/**
 * Draw-only footwork. Observe resolved travel on the world worker so a pair of
 * render frames cannot turn one change of direction into two. Never sample
 * joystick intent here. A wall, a step and a landing all change the outcome.
 */
internal class HeroPivot {
    // A short drag and release can both occur between two draws. Preserve
    // the last successful step even in reduced motion and after a wall stop.
    var facingLeft=false
        private set
    fun face(dx:Double) {
        if(dx.isFinite() && abs(dx)>1e-9 && abs(dx)<=.35) facingLeft=dx<0
    }

    private var last=-1L
    private var lastX=0.0
    private var lastY=0.0
    private var direction=0
    private var count=0
    private var fast=0
    val sprinting get()=fast==9 && frame<0
    private var start=-1L
    private var beat=-1
    // World-space roll from the plant. Only use it while moving in one
    // direction on the same floor. Never integrate a second gait clock.
    private var plant=0.0
    val turn get()=beat==0
    val travel get()=if(turn || beat==8)abs(lastX-plant) else Double.NaN
    var left=false
        private set
    var frame=-1
        private set

    fun clear() {
        fast=0
        last=-1L
        direction=0
        count=0
        start=-1L
        beat=-1
        frame=-1
        left=false
    }

    fun observe(tick:Long,x:Double,y:Double,grounded:Boolean,enabled:Boolean):Int {
        if(!enabled || !grounded || tick<0 || tick==Long.MAX_VALUE || !x.isFinite() || !y.isFinite()) {
            clear()
            return -1
        }
        if(tick==last && x==lastX && y==lastY)return frame
        val previousX=lastX
        val dx=x-previousX
        val distance=abs(dx)
        val contiguous=last>=0 && tick-last==1L && abs(y-lastY)<1e-6 && distance<=.18
        last=tick
        lastX=x
        lastY=y
        if(!contiguous) {
            fast=0
            count=0
            frame=-1
            beat=-1
            direction=0
            return -1
        }

        val next=when {
            distance<=1e-9 -> 0
            dx>=.04 -> 1
            dx<= -.04 -> -1
            else -> 2 // Precision nudges keep their distance-driven walk.
        }
        // A slow nudge, wall or turn cancels sprint on this tick. Keep the
        // normal push-off for the first eight ticks of a sustained run.
        fast=when {
            distance !in 0.09..0.115 -> 0
            next!=direction -> 1
            else -> minOf(9,fast+1)
        }
        if(next!=direction) {
            beat=when {
                count<3 || next==2 || direction==2 -> -1
                next==0 -> 4
                direction!=0 -> 0
                distance>=.055 -> 8
                else -> -1
            }
            plant=previousX
            if(next!=0)left=dx<0
            start=tick
            count=0
            direction=next
        }
        if(count<3)count++
        frame=if(beat>=0 && tick-start in 0L..7L)beat+((tick-start)/2L).toInt() else -1
        return frame
    }
}
