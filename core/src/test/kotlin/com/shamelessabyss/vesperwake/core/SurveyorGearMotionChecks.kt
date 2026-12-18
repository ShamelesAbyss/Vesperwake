package com.shamelessabyss.vesperwake.core

object SurveyorGearMotionChecks {
    fun run() {
        fun offset(stride: Float, tuck: Float, moving: Boolean = true, mining: Boolean = false, animate: Boolean = true) =
            SurveyorGearMotion.verticalOffset(stride, tuck, moving, mining, animate)
        fun angle(stride: Float, tuck: Float, moving: Boolean = true, mining: Boolean = false, animate: Boolean = true) =
            SurveyorGearMotion.rotationDegrees(stride, tuck, moving, mining, animate)

        check(offset(.8f, 0f) < 0f && kotlin.math.abs(angle(.8f, 0f) - 6.4f) < .0001f)
        check(offset(-.8f, 0f) == offset(.8f, 0f) && angle(-.8f, 0f) == -angle(.8f, 0f))
        check(offset(0f, .8f, moving = false) < 0f && angle(0f, .8f, moving = false) == 4f)
        check(offset(.8f, .8f, moving = true, mining = true) == 0f)
        check(angle(.8f, .8f, moving = true, mining = true) == 0f)
        check(offset(.8f, .8f, animate = false) == 0f && angle(.8f, .8f, animate = false) == 0f)
        check(offset(1f, 0f, moving = false) == 0f && angle(1f, 0f, moving = false) == 0f)
        check(angle(1f, 1f) == 13f && angle(-1f, 1f) == -3f)
        check(offset(4f, -2f) == offset(1f, 0f))
        check(angle(4f, -2f) == angle(1f, 0f))
        check(offset(Float.NaN, 0f).isFinite() && offset(0f, Float.POSITIVE_INFINITY).isFinite())
        check(angle(Float.NaN, 0f) == 0f && angle(0f, Float.NEGATIVE_INFINITY) == 0f)
        println("SURVEYOR_GEAR_MOTION_PASS: actual gait/tuck, mining and reduced-motion gates, bounds, malformed inputs")
    }
}
