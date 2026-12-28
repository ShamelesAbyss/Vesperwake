package com.shamelessabyss.vesperwake

/** Main-thread release gate for the normalized joystick stream, independent of buttons. */
internal class ExternalAnalogLease {
    private val blocked=LinkedHashSet<Int>()
    private fun neutral(axes:ExternalAxes)=axes.move==0.0 && axes.down==0.0 && !axes.aiming

    fun revoke(id:Int,axes:ExternalAxes) {
        if(neutral(axes) || id in blocked) return
        // Bound retained Android session IDs. Normally only one pad owns this surface.
        if(blocked.size==8) blocked.remove(blocked.first())
        blocked.add(id)
    }
    fun forget(id:Int) { blocked.remove(id) }
    fun accept(id:Int,axes:ExternalAxes):Boolean {
        if(id !in blocked) return true
        if(neutral(axes)) blocked.remove(id)
        return false // the neutral sample rearms but never claims gameplay
    }
}
