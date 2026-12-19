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
