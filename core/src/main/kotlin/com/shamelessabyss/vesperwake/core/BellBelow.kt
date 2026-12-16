package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor

data class BellSite(val x:Int,val y:Int,val lampX:Int)
enum class BellState { IDLE, TELLS, STAGGERED, BLOCKED, DODGED, HIT, DORMANT, QUIET, RETREATED }
data class BellView(val state:BellState,val site:BellSite?=null,val resonance:Int=3,val focus:Int=3,
    val remaining:Long=0L,val guardWindow:Boolean=false)

/** One explicitly awakened local encounter. No effect on saved gear, inventory, or permanent health. */
class BellBelow {
    companion object {
        const val LANE_REACH=7
        private const val BREAK=48L
        internal fun clearLane(tile:(Int,Int)->Tile,x:Int,end:Int,y:Int):Boolean {
            if(x !in -999999..999999 || end !in -999999..999999 || y !in -95..126 || abs(end-x)>LANE_REACH) return false
            val step=if(end>=x) 1 else -1
            for(i in 0..abs(end-x)) if(tile(x+i*step,y)!=Tile.AIR) return false
            return true
        }
    }
    private var world:Sandbox?=null
    private var site:BellSite?=null
    private var ends=0L; private var last=-1L; private var restUntil=0L
    private var guardLead=20
    private var held=false; private var primed=false; private var signals=3; private var focus=3
    var view=BellView(BellState.IDLE); private set
    val active:Boolean get()=site!=null
    private fun fueled(w:Sandbox,s:BellSite):Boolean {
        if(s.x !in -999997..999997 || s.y !in -95..126 || s.lampX !in -999999..999999 ||
            abs(s.lampX-s.x) !in 1..2 || !w.isPlacedLumen(s.lampX,s.y)) return false
        val toward=if(s.lampX>s.x)1 else -1
        return clearLane(w::tile,s.x,s.lampX-toward,s.y)
    }
    private fun near(w:Sandbox,s:BellSite)=abs(w.x-(s.x+.5))<=LANE_REACH && abs(w.y-(s.y+.5))<=4.0
    private fun inLane(w:Sandbox,s:BellSite)=abs(w.y-(s.y+.5))<=.68 && clearLane(w::tile,s.x,floor(w.x).toInt(),s.y)
    fun begin(w:Sandbox,s:BellSite,warningWindow:Int=20):Boolean {
        if(active || w.clockTicks>Long.MAX_VALUE-256 || !fueled(w,s) || !near(w,s)) return false
        guardLead=warningWindow.coerceIn(20,32)
        world=w; site=s; last=w.clockTicks; ends=last+42; restUntil=0; held=false; primed=false; signals=3; focus=3
        view=BellView(BellState.TELLS,s,signals,focus,42)
        return true
    }
    private fun finish(state:BellState,s:BellSite):BellView {
        site=null; world=null; view=BellView(state,s,signals,focus)
        return view
    }
    fun cancel() { site?.let { finish(BellState.RETREATED,it) } }
    fun tick(w:Sandbox,guard:Boolean):BellView {
        val s=site?:return view; val t=w.clockTicks
        if(w!==world || !near(w,s) || t>Long.MAX_VALUE-100) return finish(BellState.RETREATED,s)
        if(t<=last) return view
        if(t-last!=1L) return finish(BellState.RETREATED,s)
        last=t
        if(!fueled(w,s)) return finish(BellState.DORMANT,s)
        val rising=guard && !held; held=guard
        if(restUntil!=0L) {
            if(t<restUntil) return view
            restUntil=0; primed=false
            val tell=when(signals) { 3->42L; 2->38L; else->34L }
            ends=t+tell
            view=BellView(BellState.TELLS,s,signals,focus,tell)
            return view
        }
        val left=ends-t
        val window=left in 1L..guardLead.toLong()
        if(rising && window && inLane(w,s)) primed=true
        if(left>0) {
            view=BellView(BellState.TELLS,s,signals,focus,left,window)
            return view
        }
        val state=when {
            !clearLane(w::tile,s.x,floor(w.x).toInt(),s.y) -> BellState.BLOCKED
            !inLane(w,s) -> BellState.DODGED
            primed -> { signals--; if(signals==0) return finish(BellState.QUIET,s) else BellState.STAGGERED }
            else -> { focus--; if(focus==0) return finish(BellState.RETREATED,s) else BellState.HIT }
        }
        restUntil=t+BREAK; view=BellView(state,s,signals,focus)
        return view
    }
}
