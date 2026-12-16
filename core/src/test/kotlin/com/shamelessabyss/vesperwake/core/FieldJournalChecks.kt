package com.shamelessabyss.vesperwake.core

fun checkFieldJournal(){
    val plain=FieldJournal.pages(SurveyFacts(false,false,null))
    check(plain==listOf(FieldJournal.controls))
    check(FieldJournal.pages(SurveyFacts(false,false," ")).size==1)
    val current=FieldJournal.pages(SurveyFacts(true,true,"Three tiles west, one down."))
    check(current.map{it.title}==listOf("Working the ground","Mossbound pick","A light to come back to","The First Survey Line"))
    check(current.last().observed=="Three tiles west, one down.")
    val afterReload=FieldJournal.pages(SurveyFacts(true,false,null))
    check(afterReload.size==2 && afterReload.last().title=="Mossbound pick")
    println("Field Journal: PASS conditional pages and visit/reload truth")
}

