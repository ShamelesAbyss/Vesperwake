package com.shamelessabyss.vesperwake

fun main() {
    val windows = listOf(360 to 800, 800 to 360, 1536 to 702, 2076 to 2152, 2208 to 1768,
        1280 to 720, 1920 to 1080, 240 to 200, 3440 to 1440)
    for ((width,height) in windows) for (edge in 0..48) {
        val w=width-edge
        val h=height-edge/2
        val fit=PresentationBounds.movie(w,h,false)
        val fill=PresentationBounds.movie(w,h,true)
        check(fit.width<=w && fit.height<=h)
        check(fill.width>=w && fill.height>=h)
        check(w-fit.width<16 || h-fit.height<9)
        check(fill.width-w<16 || fill.height-h<9)
        for (box in listOf(fit,fill)) check(box.width*9==box.height*16 && box.height>0)
    }
    println("Fit and Fill passed across 441 safe pane sizes")
}
