package com.shamelessabyss.vesperwake
fun main(){
    check(campRidgeAlpha(24f,0f,true)==255 && campRidgeAlpha(24f,.60f,true)==0)
    for(i in 0..999) {
        val a=campRidgeAlpha(24f,i/1000f,true)
        val b=campRidgeAlpha(24f,(i+1)/1000f,true)
        check(a in 0..255 && a-b in 0..1)
    }
    check(campRidgeAlpha(23.99f,0f,true)==0 && campRidgeAlpha(24f,0f,false)==0)
    check(campRidgeAlpha(24f,Float.NaN,true)==0 && campRidgeAlpha(Float.POSITIVE_INFINITY,0f,true)==0)
    // Interior envelope around each entire segment is convex; safe clearance at all vertices.
    for((x,y) in listOf(.63 to -.32,1.0 to -.62,1.37 to -.32)) {
        val roofUpper = -.72 + .92*kotlin.math.abs(x-1.0)/1.1
        check(y-roofUpper >= .09 && y<.20-.065)
    }
    println("CAMP_RIDGE_PASS: exact twilight endpoints, 1,000 monotone steps, size/tier gates, finite inputs, ridge clearance")
}
