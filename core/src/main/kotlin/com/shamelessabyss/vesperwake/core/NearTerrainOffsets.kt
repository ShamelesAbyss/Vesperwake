package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Match the historical radius, row, then column order without probing non-ring offsets. */
internal inline fun forEachManhattanOffset(minRadius:Int,maxRadius:Int,visit:(Int,Int)->Unit) {
    require(minRadius in 0..maxRadius && maxRadius<=8)
    for(r in minRadius..maxRadius) for(dy in -r..r) {
        val x=r-abs(dy)
        visit(-x,dy)
        if(x!=0) visit(x,dy)
    }
}
