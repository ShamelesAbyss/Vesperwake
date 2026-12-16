package com.shamelessabyss.vesperwake.core

fun checkWorkshopQuantityFocus() {
    val inputs=listOf(null)+WorkshopQuantityKey.entries
    var compared=0
    for(capacity in listOf(0,1,2,3,16,8192)) for(focused in listOf(false,true)) for(origin in inputs) {
        for(amount in listOf(0,1,2,capacity-1,capacity,capacity+1).distinct()) {
            val expected=when {
                !focused || capacity<=1 || amount !in 1..capacity -> null
                origin==WorkshopQuantityKey.LESS && amount==1 -> WorkshopQuantityKey.MORE
                origin in listOf(WorkshopQuantityKey.MORE,WorkshopQuantityKey.MAXIMUM) && amount==capacity -> WorkshopQuantityKey.LESS
                else -> null
            }
            check(boundedWorkshopQuantityFocus(origin,amount,capacity,focused)==expected)
            compared++
        }
    }
    println("Workshop quantity keyboard focus: $compared cases; no focus handoff from touch or single-only recipe, and no handoff to Craft")
}
