// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/**
 * Verifies Operation Transcendence X permanent left movement joystick guarantees:
 * - Always-visible anchored resting stick before first touch (132 dp default diameter, 15% dead zone).
 * - Release returns handle to exact neutral center with base stationary.
 * - Left-handed mirror flips resting anchor cleanly.
 * - Simultaneous move + aim with independent pointer IDs and zero leakage.
 */
fun main() {
    val profile = ControlProfile().normalized()
    check(profile.fixed) { "Default control profile must anchor the left stick" }
    check(profile.sizeDp == 66) { "Default stick radius should be 66 dp (132 dp diameter)" }
    check(profile.deadZonePercent == 15) { "Default dead zone should be 15%" }

    val input = MobileInput()
    val w = 1080.0
    val h = 2160.0
    val r = 132.0
    input.configure(
        width = w,
        height = h,
        radius = r,
        mirrored = false,
        thumbTopFraction = profile.activationStart / 100.0,
        thumbSideFraction = profile.activationWidth / 100.0,
        deadZone = profile.deadZonePercent / 100.0,
        gain = profile.sensitivity / 100.0,
        fixed = true,
    )

    // 1. Resting stick is visible before ANY touch arrives.
    val restLeft = checkNotNull(input.restingMoveStick()) { "Resting stick must exist before first touch" }
    check(restLeft.originX < w * 0.5) { "Left-handed default resting stick must sit in lower-left quadrant" }
    check(restLeft.originY > h * 0.5) { "Resting stick must sit in lower safe area" }
    check(restLeft.dx == 0.0 && restLeft.dy == 0.0) { "Resting stick handle must be centered" }

    // 2. Small tremor inside 15% dead zone emits zero movement.
    check(input.down(1, restLeft.originX, restLeft.originY))
    input.move(1, restLeft.originX + r * 0.10, restLeft.originY)
    check(input.snapshot().moveAxis == 0.0) { "Inside 15% dead zone must stay neutral" }

    // 3. Deflecting right moves right while keeping base origin anchored; adding aim pointer does not steal move.
    input.move(1, restLeft.originX + r * 0.85, restLeft.originY)
    val moved = input.snapshot()
    check(moved.moveAxis > 0.5) { "Right deflection must move right" }
    check(moved.moveStick != null && abs(moved.moveStick.originX - restLeft.originX) < 0.01) {
        "Fixed stick base must never chase the thumb"
    }
    check(input.down(2, w - restLeft.originX, restLeft.originY))
    input.move(2, w - restLeft.originX + r * 0.5, restLeft.originY)
    val both = input.snapshot()
    check(both.moveAxis > 0.5 && both.aimActive) { "Simultaneous move + aim must remain independent" }

    // 4. Releasing move returns handle to exact neutral center while keeping resting base anchored.
    input.up(1)
    val released = input.snapshot()
    check(released.moveAxis == 0.0 && released.moveStick == restLeft) { "Released fixed stick must return to neutral center at anchor" }
    check(input.restingMoveStick() == restLeft) { "Resting base must stay anchored after release" }

    // 5. Left-handed mirror flips resting stick cleanly to right half.
    input.configure(
        width = w,
        height = h,
        radius = r,
        mirrored = true,
        thumbTopFraction = profile.activationStart / 100.0,
        thumbSideFraction = profile.activationWidth / 100.0,
        deadZone = profile.deadZonePercent / 100.0,
        gain = profile.sensitivity / 100.0,
        fixed = true,
    )
    val restRight = checkNotNull(input.restingMoveStick())
    check(restRight.originX > w * 0.5 && abs((w - restRight.originX) - restLeft.originX) < 0.01) {
        "Mirrored resting stick must flip symmetrically"
    }
    println("LIVING_PLANET_CONTROLS_CHECKS_PASSED")
}
