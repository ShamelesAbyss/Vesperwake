// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/** Pure one-shot admission model; never claims presentation, GPU timing or actual HOME. */
internal class SameRootReadiness(
    private val homeReady:Boolean,private val startedNs:Long,
    private val budgetNs:Long=4_000_000_000,
) {
    data class Scope(
        val sceneW:Int,val sceneH:Int,val visibleWhole:Boolean,val identityTransform:Boolean,
        val displayId:Int,val rotation:Int,
        val screenX:Int,val screenY:Int,val displayW:Int,val displayH:Int,
        val surfaceX:Int,val surfaceY:Int,val surfaceW:Int,val surfaceH:Int,
        val windowX:Int,val windowY:Int,val windowW:Int,val windowH:Int,
    )
    data class Draw(
        val activity:Any,val windowToken:Any?,val controller:Any?,val scope:Scope,
        val ordinal:Long,val resumed:Boolean,val focused:Boolean,val attached:Boolean,
    )
    enum class Status {
        HOME_NONPASS, DEADLINE, NOT_RESUMED, NOT_FOCUSED, NOT_ATTACHED,
        WINDOW_IDENTITY_MISSING, GEOMETRY_NONPASS, FIRST_EXACT_DRAW, SAME_DRAW_WAIT,
        ROOT_SCOPE_CHANGED, REVOKED, READY,
    }
    private var first:Draw?=null
    private var ready:Draw?=null
    private var closed:Status?=null
    private var lastNs=startedNs
    init { require(startedNs>=0 && budgetNs in 1..4_000_000_000L) }

    /** Called only from distinct, real instances of the fixture View.onDraw. */
    fun observe(nowNs:Long,draw:Draw):Status {
        if(!homeReady) return Status.HOME_NONPASS
        closed?.let { return it }
        if(ready!=null) return revalidate(nowNs,draw)
        if(!timeValid(nowNs) || nowNs-startedNs>=budgetNs) return stop(Status.DEADLINE)
        val checked=admission(draw)
        val pin=first
        if(checked!=null) return if(pin==null) checked else stop(checked)
        if(pin==null) {
            first=draw
            return Status.FIRST_EXACT_DRAW
        }
        if(!matches(pin,draw)||draw.ordinal<pin.ordinal) return stop(Status.ROOT_SCOPE_CHANGED)
        if(draw.ordinal==pin.ordinal) return Status.SAME_DRAW_WAIT
        if(draw.ordinal-pin.ordinal!=1L) return stop(Status.ROOT_SCOPE_CHANGED)
        ready=draw
        return Status.READY
    }
    /** On UI thread before use after initial handshake; not a new draw and no renewed budget. */
    fun revalidate(nowNs:Long,draw:Draw):Status {
        if(!homeReady) return Status.HOME_NONPASS
        closed?.let { return it }
        val pin=ready ?: return Status.ROOT_SCOPE_CHANGED
        if(!timeValid(nowNs)) return stop(Status.ROOT_SCOPE_CHANGED)
        admission(draw)?.let { return stop(it) }
        if(!matches(pin,draw)||draw.ordinal<pin.ordinal) return stop(Status.ROOT_SCOPE_CHANGED)
        return Status.READY
    }
    /** Owner invokes at the same original deadline even if no View draw ever arrived. */
    fun onDeadline(nowNs:Long):Status {
        if(!homeReady) return Status.HOME_NONPASS
        closed?.let { return it }
        if(ready!=null) return Status.READY
        // An early watchdog tick cannot open or extend the original acceptance window.
        require(nowNs>=startedNs && nowNs-startedNs>=budgetNs)
        return stop(Status.DEADLINE)
    }
    /** Real pause/detach/focus-loss callbacks must call this after the first exact draw.
     * Before first eligible draw ordinary Activity creation is allowed to settle. */
    fun invalidate() {
        if(first!=null && closed==null) stop(Status.REVOKED)
    }
    private fun timeValid(nowNs:Long):Boolean {
        if(nowNs<lastNs) return false
        lastNs=nowNs
        return true
    }
    private fun stop(status:Status):Status {
        closed=status
        first=null
        ready=null
        return status
    }
    private fun matches(a:Draw,b:Draw):Boolean=a.activity===b.activity &&
        a.windowToken===b.windowToken && a.controller===b.controller && a.scope==b.scope
    private fun admission(d:Draw):Status? {
        if(!d.resumed) return Status.NOT_RESUMED
        if(!d.focused) return Status.NOT_FOCUSED
        if(!d.attached) return Status.NOT_ATTACHED
        if(d.windowToken==null||d.controller==null) return Status.WINDOW_IDENTITY_MISSING
        val s=d.scope
        if(d.ordinal<=0||s.sceneW!=974||s.sceneH!=654||!s.visibleWhole||!s.identityTransform||
            s.displayId!=0||s.rotation!=0||
            !inside(s.screenX,s.screenY,s.displayW,s.displayH)||
            !inside(s.surfaceX,s.surfaceY,s.surfaceW,s.surfaceH)||
            !inside(s.windowX,s.windowY,s.windowW,s.windowH)) return Status.GEOMETRY_NONPASS
        return null
    }
    private fun inside(x:Int,y:Int,w:Int,h:Int)=x>=0 && y>=0 && x.toLong()+974<=w && y.toLong()+654<=h
}
