package com.shamelessabyss.vesperwake
fun main() {
    for ((day, detail) in listOf(.80f to true,.375f to true,.15f to true,.15f to false))
        println("$day,$detail,${campRidgeAlpha(40f,day,detail)}")
}
