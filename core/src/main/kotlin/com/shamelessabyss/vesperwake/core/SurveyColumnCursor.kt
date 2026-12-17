package com.shamelessabyss.vesperwake.core

/** Same horizontal geometry as the SurveyContourPainter; no values are generated here. */
object SurveyColumnLayout {
    fun inset(w:Int,h:Int)=minOf(w,h)*.055f
    fun drawable(w:Int,h:Int,n:Int):Boolean =
        (n==48 || n==96) && w in (n*3)..4096 && h in 105..2048 && w-2f*inset(w,h)>=n*3f

    fun slotAt(x:Float,w:Int,h:Int,n:Int):Int? {
        if(!drawable(w,h,n) || !x.isFinite()) return null
        val edge=inset(w,h)
        if(x<edge || x>=w-edge) return null
        return (((x-edge)*n)/(w-2f*edge)).toInt().takeIf { it in 0 until n }
    }
}

data class SurveyObservedColumn(val worldX:Int,val surfaceY:Int,val belt:Int,
    val glassblight:Int,val hushwell:Int)

/** Immutable column records align exactly to painter sample slots. A missing slot stays missing. */
class SurveyColumnCursor(columns:List<SurveyObservedColumn?>) {
    enum class Step { LEFT, RIGHT, FIRST, LAST }
    private val observed=columns.toTypedArray()
    private var picked:Int?=null

    init {
        require(observed.size==48 || observed.size==96)
        var last:Int?=null
        for(col in observed) {
            if(col==null) continue
            require(last==null || col.worldX>last)
            require(col.belt in 0..2 && col.glassblight in -1..100 && col.hushwell in -1..100)
            last=col.worldX
        }
    }
    companion object {
        /** Bind the legend to the same progressive evidence used by the contour painter. */
        fun fromTransect(resolution:SurveyTransect.Resolution,rows:List<SurveyTransect.Column>):SurveyColumnCursor {
            require(rows.size<=resolution.columns)
            val columns=MutableList<SurveyObservedColumn?>(resolution.columns){null}
            for(row in rows) {
                require(row.index in columns.indices && columns[row.index]==null)
                val belt=when(row.belt) {
                    RegionBlueprint.Belt.CINDER -> SurveyContour.CINDER
                    RegionBlueprint.Belt.GLOAM -> SurveyContour.GLOAM
                    RegionBlueprint.Belt.VERDANT -> SurveyContour.VERDANT
                }
                columns[row.index]=SurveyObservedColumn(row.x,row.surfaceY,belt,
                    row.shallow?.signal?.crustPotential?:SurveyContour.NOT_SAMPLED,
                    row.deep?.signal?.dampingPotential?:SurveyContour.NOT_SAMPLED)
            }
            return SurveyColumnCursor(columns)
        }
    }
    val current:SurveyObservedColumn? get()=picked?.let { observed[it] }
    val selectedSlot:Int? get()=picked
    fun touch(x:Float,width:Int,height:Int):Boolean {
        val slot=SurveyColumnLayout.slotAt(x,width,height,observed.size) ?: return false
        if(observed[slot]==null) return false
        return choose(slot)
    }
    fun has(step:Step):Boolean {
        val slot=destination(step)
        return slot>=0 && slot!=picked
    }
    fun move(step:Step):Boolean {
        val slot=destination(step)
        return slot>=0 && choose(slot)
    }
    private fun choose(slot:Int):Boolean {
        if(picked==slot) return false
        picked=slot
        return true
    }
    private fun destination(step:Step):Int {
        var i=when(step) {
            Step.LEFT -> (picked ?: observed.size)-1
            Step.RIGHT -> (picked ?: -1)+1
            Step.FIRST -> 0
            Step.LAST -> observed.lastIndex
        }
        val d=if(step==Step.LEFT || step==Step.LAST) -1 else 1
        while(i in observed.indices) {
            if(observed[i]!=null) return i
            i+=d
        }
        return -1
    }
}
