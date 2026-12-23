package com.shamelessabyss.vesperwake

/** Pixel geometry shared by the opening and the game. No display-wide metrics. */
internal data class PresentationBounds(val width:Int, val height:Int) {
    companion object {
        fun movie(w:Int, h:Int):PresentationBounds {
            // The packaged master is 16:9. The largest exact-ratio rectangle inside this safe pane.
            val units = minOf(w/16,h/9).coerceAtLeast(0)
            return PresentationBounds(16*units,9*units)
        }
    }
}
