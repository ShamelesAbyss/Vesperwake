package com.shamelessabyss.vesperwake.core

fun main() {
    val a=SurveyTableExhibit.read()
    val b=SurveyTableExhibit.read()
    check(a.heading=="The Survey Table" && a.scope.contains("512 × 192") && a.scope==b.scope)
    val cursor=a.cursor() 
    check(cursor.move(SurveyColumnCursor.Step.FIRST))
    val actual=buildList {
        add(checkNotNull(cursor.current))
        while(cursor.move(SurveyColumnCursor.Step.RIGHT)) add(checkNotNull(cursor.current))
    }
    check(actual.size==48 && actual.first().worldX==-256 && actual.last().worldX==255)
    check(actual.zipWithNext().all { (x,y)->x.worldX<y.worldX })
    check(actual.count { it.glassblight>0 }==9 && actual.none { it.hushwell>0 })
    check(a.contour.columns==48 && a.contour.hasShallow && !a.contour.hasDeep)
    check(!SurveyColumnLayout.drawable(144,150,48) && SurveyColumnLayout.drawable(540,200,48))
    val reopened=checkNotNull(SurveyTableExhibit.fromSeal(a.seal))
    check(reopened.scope==a.scope && reopened.seal==a.seal)
    val reprise=reopened.cursor()
    check(reprise.move(SurveyColumnCursor.Step.FIRST) && reprise.current==actual.first())
    check(reprise.move(SurveyColumnCursor.Step.LAST) && reprise.current==actual.last())
    val plan=LivingWorldPlan(LivingWorldDescriptor(LivingWorldDescriptor.Size.MEDIUM,-117),
        RegionCaves.VERSION,RegionAnomalies.Mode.HUSHWELL)
    val distinct=checkNotNull(SurveyTableExhibit.fromSeal(CartographersSeal.encode(plan)))
    check(distinct.seedLabel=="-117" && distinct.scope.contains("Medium") &&
        distinct.scope.contains("Hushwell") && distinct.scope.contains("Gallery v1 retained"))
    check(SurveyTableExhibit.fromSeal(a.seal+" ")==null && a.cursor().move(SurveyColumnCursor.Step.FIRST))
    println("SURVEY_SEAL_EXHIBIT_PASS: exact default reopen, alternate preview, unsupported seal refusal")
    println("Survey panel PASS: exact f09/4e02 48-column bridge, 9 positive samples, geometry rejects clipped 144px contour.")
}
