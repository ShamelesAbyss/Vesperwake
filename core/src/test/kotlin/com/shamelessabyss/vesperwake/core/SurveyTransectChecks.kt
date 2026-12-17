package com.shamelessabyss.vesperwake.core

fun main() {
    var tested=0
    for(s in LivingWorldDescriptor.Size.entries) for(r in SurveyTransect.Resolution.entries) {
        val b=RegionBlueprint(42)
        val p=LivingWorldPlan(LivingWorldDescriptor(s,42),1,RegionAnomalies.Mode.HUSHWELL)
        val t=SurveyTransect(p,r); val n=r.columns
        val endpoints=t.slice(0,2)
        check(endpoints.map{it.index}==listOf(0,n-1))
        check(endpoints.map{it.x}==listOf(s.left*32,(s.right+1)*32-1))
        check(t.slice(2,1).single().index==(n-1)/2)
        val combined=endpoints+t.slice(2,13)+t.slice(15,n-15)
        check(combined==t.slice(0,n) && t.slice(n,0).isEmpty())
        val sorted=combined.sortedBy{it.index}
        check(sorted.map{it.index}==(0 until n).toList())
        check(sorted.zipWithNext().all{(a,z)->z.x>a.x})
        val gaps=sorted.zipWithNext().map{(a,z)->z.x-a.x}
        check(gaps.max()-gaps.min()<=1)
        val sparse=SurveyContour.fromColumns(r,endpoints,-19,37)
        check(sparse.sampled(0) && sparse.sampled(n-1) && !sparse.sampled(1))
        check(sparse.shallow(1)==SurveyContour.NOT_SAMPLED && sparse.shallow(0)==0)
        check(runCatching{sparse.height01(1)}.exceptionOrNull() is IllegalArgumentException)
        check(runCatching{SurveyContour.fromColumns(r,endpoints+endpoints.first(),-19,37)}.exceptionOrNull() is IllegalArgumentException)
        val full=SurveyContour.fromColumns(r,combined,-19,37)
        val cursor=SurveyColumnCursor.fromTransect(r,combined)
        val sparseCursor=SurveyColumnCursor.fromTransect(r,endpoints)
        val inset=SurveyColumnLayout.inset(520,167)
        val width=(520-2f*inset)/n
        check(!sparseCursor.touch(inset+width*1.5f,520,167))
        check(sparseCursor.move(SurveyColumnCursor.Step.RIGHT) && sparseCursor.current?.worldX==sorted.first().x)
        check(sparseCursor.move(SurveyColumnCursor.Step.RIGHT) && sparseCursor.current?.worldX==sorted.last().x)
        check(!sparseCursor.has(SurveyColumnCursor.Step.RIGHT))
        check(runCatching{SurveyColumnCursor.fromTransect(r,endpoints+endpoints.first())}.isFailure)
        for(c in sorted) {
            check(c.surfaceY==b.column(c.x).surfaceY && c.belt==b.column(c.x).belt)
            check(c.shallow==p.tile(c.x,c.surfaceY+4) && c.deep==p.tile(c.x,c.surfaceY+28))
            check(full.sampled(c.index) && full.height01(c.index) in 0f..1f)
            check(full.deep(c.index)==c.deep?.signal?.dampingPotential)
            check(cursor.touch(inset+width*(c.index+.5f),520,167))
            check(cursor.current==SurveyObservedColumn(c.x,c.surfaceY,full.belt(c.index),
                full.shallow(c.index),full.deep(c.index)))
            tested++
        }
        check(runCatching{t.slice(n-1,2)}.exceptionOrNull() is IllegalArgumentException)
        check(runCatching{t.slice(1,Int.MAX_VALUE)}.exceptionOrNull() is IllegalArgumentException)
        check(runCatching{t.xAt(-1)}.exceptionOrNull() is IllegalArgumentException)
    }
    val h=IntArray(48){0}; val belt=IntArray(48){SurveyContour.GLOAM}; val v=IntArray(48)
    val frame=SurveyContour.snapshot(h,belt,v,v,-19,37)
    h[0]=38; belt[0]=SurveyContour.VERDANT; v[0]=99
    check(frame.belt(0)==SurveyContour.GLOAM && frame.shallow(0)==0 && frame.height01(0)<1f)
    check(tested==864)
    println("SURVEY_CONTOUR_PASS: 864 actual rows, precise endpoint/midpoint waves, no sampled-zero conflation")
}
