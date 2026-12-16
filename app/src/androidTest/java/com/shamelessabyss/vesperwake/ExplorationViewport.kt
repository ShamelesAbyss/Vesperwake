package com.shamelessabyss.vesperwake

/** Evidence from the focused world View, not from the command-line scenario label. */
internal data class ExplorationViewport(val widthPx:Int,val heightPx:Int,val smallestDp:Int,val densityDpi:Int) {
    init { require(widthPx>0 && heightPx>0 && smallestDp>0 && densityDpi>0) }
    val kind:String get()=when {
        widthPx>heightPx -> "wide"
        widthPx<heightPx && smallestDp<600 -> "compact"
        widthPx<heightPx -> "portrait"
        else -> "square"
    }
    fun supports(requested:String)=requested=="observed" || requested==kind && (kind=="compact" || kind=="wide")
    fun checkpoint(phase:String):String {
        require(phase=="begin" || phase=="end")
        return "exploration-viewport-$phase-$kind-${widthPx}x${heightPx}-sw$smallestDp-dpi$densityDpi"
    }
}
