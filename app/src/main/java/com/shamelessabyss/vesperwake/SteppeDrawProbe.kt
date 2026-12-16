package com.shamelessabyss.vesperwake

/** Only created by debug test tag when the target tuple was drawn by the game. */
data class SteppeDrawProbe(
    val centerX:Double,val centerY:Double,val tile:Float,val mx:Float,val my:Float,
    val windowX:Int,val windowY:Int,val seen:Int,
)
