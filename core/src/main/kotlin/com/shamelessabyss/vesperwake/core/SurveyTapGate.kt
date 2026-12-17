package com.shamelessabyss.vesperwake.core

/** Caller-owned, isolated input recognizer. Never installs a listener or edits preview data. */
class SurveyTapGate(slopPx:Float) {
    private val limit:Float
    private var pointer:Int?=null
    private var x0=0f
    private var y0=0f
    init { require(slopPx.isFinite() && slopPx in 0f..160f); limit=slopPx*slopPx }

    fun down(id:Int,x:Float,y:Float) {
        cancel()
        if(id>=0 && x.isFinite() && y.isFinite()) {
            pointer=id; x0=x; y0=y
        }
    }
    fun move(id:Int,x:Float,y:Float) {
        if(pointer!=id || !within(x,y)) cancel()
    }
    /** Commit only an uncancelled small tap. An excursion cannot return and masquerade as a tap. */
    fun up(id:Int,x:Float,y:Float):Float? {
        val accepted=pointer==id && within(x,y)
        cancel()
        return if(accepted) x else null
    }
    fun cancel() { pointer=null }

    private fun within(x:Float,y:Float):Boolean {
        val dx=x-x0; val dy=y-y0
        return x.isFinite() && y.isFinite() && dx*dx+dy*dy<=limit
    }
}
