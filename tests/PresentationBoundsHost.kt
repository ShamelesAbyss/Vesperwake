package com.shamelessabyss.vesperwake

fun main() {
    val windows = listOf(360 to 800, 800 to 360, 1536 to 702, 2076 to 2152, 2208 to 1768,
        1280 to 720, 1920 to 1080, 240 to 200, 3440 to 1440)
    for ((width,height) in windows) for (edge in 0..48) {
        val w=width-edge
        val h=height-edge/2
        val fit=PresentationBounds.movie(w,h)
        check(fit.width<=w && fit.height<=h)
        check(w-fit.width<16 || h-fit.height<9)
        check(fit.width*9==fit.height*16 && fit.height>0)
        check(PresentationBounds.movie(fit.width,fit.height)==fit)
    }
    for ((w,h) in listOf(0 to 0,0 to 720,1280 to 0))
        check(PresentationBounds.movie(w,h)==PresentationBounds(0,0))
    println("Whole-film fit passed across 441 safe pane sizes and three transient zero-size panes")
}
