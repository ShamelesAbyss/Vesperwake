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
    for(w in 240..1600 step 7) for(h in 200..1200 step 11) {
        for(shape in FrameShape.entries) {
            val r=shape.inside(w,h,240,200)
            check(r.width in 240..w && r.height in 200..h)
            if(shape==FrameShape.AUTO) check(r==PresentationBounds(w,h))
            else {
                val wide=maxOf(r.width,r.height)
                val short=minOf(r.width,r.height)
                if(wide*shape.b!=short*shape.a) {
                    check(r==PresentationBounds(w,h))
                    val k=minOf(maxOf(w,h)/shape.a,minOf(w,h)/shape.b)
                    check(k*(if(w>=h) shape.a else shape.b)<240 || k*(if(w>=h) shape.b else shape.a)<200)
                } else check(wide+shape.a>maxOf(w,h) || short+shape.b>minOf(w,h))
            }
        }
    }
    println("Fit and Fill passed across 441 safe pane sizes")
}
