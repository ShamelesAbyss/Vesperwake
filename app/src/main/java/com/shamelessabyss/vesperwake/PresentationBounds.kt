package com.shamelessabyss.vesperwake

/** Pixel geometry shared by the opening and the game. No display-wide metrics. */
internal data class PresentationBounds(val width:Int, val height:Int) {
    companion object {
        fun movie(w:Int, h:Int, fill:Boolean):PresentationBounds {
            // The packaged master is 16:9. Expand outwards for crop, inwards for fit.
            val units = if (fill) maxOf((w+15)/16, (h+8)/9) else minOf(w/16,h/9)
            return PresentationBounds(16*units,9*units)
        }
    }
}

internal enum class FrameShape(val label:String,val a:Int,val b:Int) {
    AUTO("Auto · native window",0,0), WIDE("16:9",16,9), CLASSIC("4:3",4,3);

    fun inside(w:Int,h:Int,minWidth:Int,minHeight:Int):PresentationBounds {
        val auto=PresentationBounds(w,h)
        if(this==AUTO) return auto
        val x=if(w>=h) a else b
        val y=if(w>=h) b else a
        val k=minOf(w/x,h/y)
        return if(k*x>=minWidth && k*y>=minHeight) PresentationBounds(k*x,k*y) else auto
    }
}
