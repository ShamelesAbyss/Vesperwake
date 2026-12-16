package com.shamelessabyss.vesperwake.core
fun main() {
    for(n in listOf(48,96)) {
        val input=MutableList<SurveyObservedColumn?>(n){null}
        input[3]=SurveyObservedColumn(-18,12,1,-1,0)
        input[6]=SurveyObservedColumn(7,9,2,55,-1)
        input[n-1]=SurveyObservedColumn(55,16,0,0,21)
        val model=SurveyColumnCursor(input)
        input[3]=null
        val w=360; val h=180; val margin=SurveyColumnLayout.inset(w,h)
        fun cx(i:Int)=margin+(w-2*margin)*(i+.5f)/n
        check(!model.touch(Float.NaN,w,h) && !model.touch(margin-1f,w,h))
        check(!model.touch(cx(4),w,h) && model.current==null)
        check(model.touch(cx(3),w,h) && model.current?.worldX==-18 && model.current?.glassblight==-1 && model.current?.hushwell==0)
        check(!model.touch(cx(4),w,h) && model.current?.worldX==-18)
        check(model.move(SurveyColumnCursor.Step.RIGHT) && model.current?.worldX==7)
        check(model.move(SurveyColumnCursor.Step.LAST) && model.current?.worldX==55)
        check(!model.move(SurveyColumnCursor.Step.RIGHT) && !model.has(SurveyColumnCursor.Step.RIGHT))
        check(model.move(SurveyColumnCursor.Step.FIRST) && model.selectedSlot==3)
        check(!model.move(SurveyColumnCursor.Step.LEFT))
        check(SurveyColumnLayout.slotAt(w-margin,w,h,n)==null)
        check(SurveyColumnLayout.slotAt(n*1.5f,n*3,h,n)==null)
        check(!model.touch(cx(3),n*3,h))
    }
    check(!SurveyColumnCursor(List(48){null}).has(SurveyColumnCursor.Step.RIGHT))
    check(runCatching { SurveyColumnCursor(List(48){SurveyObservedColumn(2,1,0,0,0)}) }.isFailure)
    println("Survey selection: 48/96 sampled columns, gaps, exact coordinates, case-independent controls, immutable snapshot")
}
