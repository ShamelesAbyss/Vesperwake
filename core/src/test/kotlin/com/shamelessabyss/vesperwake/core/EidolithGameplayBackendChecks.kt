// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import com.shamelessabyss.vesperwake.core.EidolithGameplayBackend.Action
import com.shamelessabyss.vesperwake.core.EidolithGameplayBackend.AngleDriver
import com.shamelessabyss.vesperwake.core.EidolithGameplayBackend.State

fun main() {
    val policy = EidolithGameplayBackend
    val angle = policy.identifyAngle("ANGLE (Imagination, Vulkan 1.3.0 (PowerVR), Driver)", "OpenGL ES 3.2 (ANGLE)")
    check(angle == AngleDriver.GLES_ON_VULKAN)
    check(policy.identifyAngle("PowerVR Vulkan 1.3 (ANGLE disabled)", "OpenGL ES 3.2") == AngleDriver.OTHER_GLES)
    check(policy.identifyAngle("ANGLE (Imagination, OpenGL ES 3.2, Driver)", "OpenGL ES 3.2") == AngleDriver.OTHER_ANGLE_BACKEND)
    check(policy.identifyAngle("ANGLE (Imagination, Vulkan 1.3, Driver)", null) == AngleDriver.UNVERIFIED)
    check(policy.identifyAngle("ANGLE (Imagination, Vulkan 1.3, Driver)", "Vulkan 1.3") == AngleDriver.UNVERIFIED)
    check(policy.identifyAngle("ANGLE (${"x".repeat(513)}, Vulkan 1.3)", "OpenGL ES 3.2") == AngleDriver.UNVERIFIED)
    for (glState in State.entries) for (driver in AngleDriver.entries) {
        check(policy.choose(State.READY, false, glState, driver) == Action.SHOW_VULKAN)
        for (pending in listOf(State.STARTING, State.RESIZING, State.NOT_STARTED))
            check(policy.choose(pending, false, glState, driver) == Action.WAIT)
        for (failure in listOf(State.FAILED, State.UNAVAILABLE)) {
            check(policy.choose(failure, false, glState, driver) == Action.WAIT)
            val expected = when (glState) {
                State.NOT_STARTED -> Action.START_ANGLE
                State.STARTING, State.RESIZING -> Action.WAIT
                State.READY -> if (driver == AngleDriver.GLES_ON_VULKAN) Action.SHOW_ANGLE else Action.BLOCK
                State.UNAVAILABLE, State.FAILED -> Action.BLOCK
            }
            check(policy.choose(failure, true, glState, driver) == expected)
        }
    }
    println("EIDOLITH_BACKEND_PASS: direct Vulkan first, then retired-and-verified ANGLE; no Canvas")
}
