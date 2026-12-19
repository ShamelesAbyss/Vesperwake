// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Routing for the strict gameplay preview; a probe is not a playable backend. */
object EidolithGameplayBackend {
    enum class State { NOT_STARTED, STARTING, RESIZING, READY, UNAVAILABLE, FAILED }
    enum class Action { WAIT, SHOW_VULKAN, START_ANGLE, SHOW_ANGLE, BLOCK }
    enum class AngleDriver { UNVERIFIED, OTHER_GLES, OTHER_ANGLE_BACKEND, GLES_ON_VULKAN }

    /** Read GL_RENDERER and GL_VERSION on the actual current, game-owned EGL context. */
    fun identifyAngle(renderer: String?, version: String?): AngleDriver {
        val r = renderer?.trim()?.takeIf { it.length in 1..512 } ?: return AngleDriver.UNVERIFIED
        val v = version?.trim()?.takeIf { it.length in 1..512 } ?: return AngleDriver.UNVERIFIED
        if (!v.startsWith("OpenGL ES ", ignoreCase = true)) return AngleDriver.UNVERIFIED
        if (!r.startsWith("ANGLE (", ignoreCase = true)) return AngleDriver.OTHER_GLES
        // The prefix identifies the implementation. Require an independent Vulkan token in its renderer.
        return if (Regex("""\bVulkan\s+[0-9]+\.[0-9]+\b""", RegexOption.IGNORE_CASE).containsMatchIn(r))
            AngleDriver.GLES_ON_VULKAN else AngleDriver.OTHER_ANGLE_BACKEND
    }

    /**
     * Caller supplies only state for the current surface generation. "READY" means a
     * complete scene was verified on that surface, not a successful submit or driver string.
     * A disabled or failed Vulkan owner must finish retirement before ANGLE can take the surface.
     */
    fun choose(vulkan: State, vulkanRetired: Boolean, angle: State, driver: AngleDriver): Action {
        return when (vulkan) {
            State.NOT_STARTED, State.STARTING, State.RESIZING -> Action.WAIT
            State.READY -> Action.SHOW_VULKAN
            State.UNAVAILABLE, State.FAILED -> if (!vulkanRetired) Action.WAIT else when (angle) {
                State.NOT_STARTED -> Action.START_ANGLE
                State.STARTING, State.RESIZING -> Action.WAIT
                State.READY -> if (driver == AngleDriver.GLES_ON_VULKAN) Action.SHOW_ANGLE else Action.BLOCK
                State.UNAVAILABLE, State.FAILED -> Action.BLOCK
            }
        }
    }
}
