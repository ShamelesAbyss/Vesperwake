package com.shamelessabyss.vesperwake

import android.content.Context
import kotlin.math.abs

/** Inject reported Float values at the Android adapter boundary, not a physical controller. */
internal fun qualifyReportedControllerAxes(context:Context) {
    fun axis(raw:Float)=normalizeReportedAxis(raw,-2f,4f,.2f)
    fun same(a:Double,b:Double)=abs(a-b)<1e-12
    check(axis(0f)==0.0 && axis(4f)==1.0 && axis(-2f)==-1.0)
    check(axis(8f)==1.0 && axis(-8f)==-1.0)
    check(axis(-.25f)==0.0 && axis(.50f)==0.0)
    check(same(axis(1f),(.25-.14)/.86) && same(axis(-1f),(-.50+.14)/.86))
    check(normalizeReportedAxis(.5f,0f,1f,0f)==0.0) // trigger is not centered
    check(normalizeReportedAxis(.5f,-.1f,1f,0f)==0.0) // adapter Float boundary
    check(normalizeReportedAxis(Float.NaN,-2f,4f,.2f)==0.0)
    val published=mutableListOf<ExternalAxes>()
    val jumpRevoked=mutableListOf<Int>()
    val used=mutableListOf<Boolean>()
    val device=31
    val controls=ExternalControls(context,published::add,{ error("Axis input jumped") },
        used::add,{}, { error("Axis input queued a controller jump") },jumpRevoked::add)
    fun packet(move:Float,aim:Float)=controls.onJoystickPacket(device,ExternalAxes(axis(move),axis(aim),0.0))
    val deflected=ExternalAxes(1.0,-1.0,0.0)
    packet(4f,-2f)
    check(published.last()==deflected)
    controls.reset()
    check(published.last()==ExternalAxes())
    var size=published.size
    packet(4f,-2f)
    check(published.size==size) // held movement/aim cannot revive
    packet(.5f,-.25f) // both within independent side-relative dead zones
    check(published.size==size) // neutral rearms but publishes nothing
    packet(4f,-2f)
    check(published.size==size+1 && published.last()==deflected)
    controls.onDeviceLost(device,removed=false)
    check(jumpRevoked==listOf(device) && published.last()==ExternalAxes())
    size=published.size
    packet(4f,-2f)
    check(published.size==size)
    packet(0f,0f)
    check(published.size==size)
    packet(4f,-2f)
    check(published.size==size+1 && published.last()==deflected)
    controls.onDeviceLost(device,removed=true)
    check(jumpRevoked==listOf(device,device) && published.last()==ExternalAxes() && used.isEmpty())
}
