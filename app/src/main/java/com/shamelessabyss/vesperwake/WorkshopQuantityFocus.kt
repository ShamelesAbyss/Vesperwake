package com.shamelessabyss.vesperwake

internal enum class WorkshopQuantityKey { LESS, MORE, MAXIMUM }

/** Native input focus is separate from screen-reader focus and never lands on Craft. */
internal fun boundedWorkshopQuantityFocus(
    source:WorkshopQuantityKey?, amount:Int, capacity:Int, keyboardFocused:Boolean,
):WorkshopQuantityKey? {
    if(!keyboardFocused || capacity<=1 || amount !in 1..capacity) return null
    return when(source) {
        WorkshopQuantityKey.LESS -> if(amount==1) WorkshopQuantityKey.MORE else null
        WorkshopQuantityKey.MORE,WorkshopQuantityKey.MAXIMUM ->
            if(amount==capacity) WorkshopQuantityKey.LESS else null
        null -> null
    }
}
