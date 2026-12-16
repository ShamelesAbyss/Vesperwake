package com.shamelessabyss.vesperwake

/** Active ordinary slots are status rows; a debug active read-only slot still offers recovery. */
internal fun expeditionRowActionable(active:Boolean,readOnly:Boolean,debug:Boolean):Boolean =
    !active || (debug && readOnly)
