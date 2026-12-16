package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

data class HopStep(val x:Int,val floorY:Int,val direction:Int)

/** Optional, session-only safe-step assist. Never jumps gaps or works during tool use. */
class AutoHop {
    private var consumed:HopStep?=null
    private var direction=0
    fun reset() { consumed=null; direction=0 }
    fun request(world:Sandbox,axis:Double,toolActive:Boolean):Boolean {
        if(!axis.isFinite() || abs(axis)<.22) { reset(); return false }
        val sign=if(axis>0) 1 else -1
        if(sign!=direction) { consumed=null; direction=sign }
        if(toolActive) return false
        val target=world.assistedStep(axis) ?: return false
        if(target==consumed) return false
        consumed=target
        return true
    }
}
