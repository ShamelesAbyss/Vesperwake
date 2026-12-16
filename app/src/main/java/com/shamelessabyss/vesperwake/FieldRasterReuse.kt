package com.shamelessabyss.vesperwake

/** Caller owns one world instance; window equality includes viewport geometry and cell origin. */
internal fun fieldRasterReusable(visibleEpoch:Long,worldEpoch:Long,sameWindow:Boolean):Boolean =
    sameWindow && visibleEpoch==worldEpoch
