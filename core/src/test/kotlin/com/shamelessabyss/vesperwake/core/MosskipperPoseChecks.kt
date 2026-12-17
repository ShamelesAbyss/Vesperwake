package com.shamelessabyss.vesperwake.core

internal fun verifyMosskipperPose() {
    val pose = MosskipperPose
    for (input in listOf(0f, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) {
        val phase = pose.phase(input)
        check(phase == 0f)
        check(pose.swing(phase) == 0f && pose.bob(phase) == 0f && pose.leafDegrees(phase) == 0f)
    }
    check(pose.phase(-4f) == -1f && pose.phase(4f) == 1f)
    var previous = 0f
    for (i in 0..1000) {
        val phase = i/1000f
        val swing = pose.swing(phase)
        check(swing in previous..1f)
        previous = swing
        check(pose.swing(-phase) == 0f) // opposing foot always has zero lift and reach
        check(pose.bob(phase) in 0f..0.013f && pose.bob(phase) == pose.bob(-phase))
        check(pose.leafDegrees(phase) in 0f..9f && pose.leafDegrees(phase) == -pose.leafDegrees(-phase))
        check(pose.lift(swing) in 0f..0.061f && pose.reach(swing) in 0f..0.046f)
        // The rounded toe radius is .0245. No pose places either toe below the floor.
        check(-.035f-pose.lift(swing)+.0245f < 0f)
        check(-.038f-pose.lift(swing)+.0245f < 0f)
    }
    check(pose.swing(.001f) < .0000011f && pose.bob(.001f) < .00000002f)
    check(pose.lift(pose.swing(1f)) == .061f)
}
