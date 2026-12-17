package com.shamelessabyss.vesperwake.core

/**
 * Space may activate a focused native button or be owned as the gameplay jump key.
 * An unrelated held movement key never gives the game ownership of Space's release.
 */
fun spaceUsesNativePath(buttonFocused:Boolean,down:Boolean,ownedAsJump:Boolean):Boolean =
    !ownedAsJump && (!down || buttonFocused)
