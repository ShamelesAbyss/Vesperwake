// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.os.SystemClock
import kotlin.math.floor

/**
 * Two touch-only legs of the Moonfir Lodge journey. WaterJourney owns the
 * taps, screenshots and verified saves. The two legs run in separate app
 * processes. No quantity, session or position is restored by the test.
 */
internal object NightLoft {
    fun replay(
        route: String,
        start: DrawnPrisma,
        hit: (String) -> Unit,
        labels: () -> List<String>,
        photo: (String) -> Unit,
        openFromVerifiedStall: (() -> Unit)? = null
    ) {
        check(route == "camp" || route == "homecheck")
        check(start.nativeSeed == 2047400137L && start.profile == 0 &&
            floor(start.x) == 294.0 && start.grounded) {
            "Expected the Moonfir Grove home at column 294, found ${start.nativeSeed} at ${start.x},${start.y}"
        }

        fun requireScreen(description: String, accept: (List<String>) -> Boolean) {
            val end = SystemClock.uptimeMillis() + 8_000
            do {
                if (accept(labels())) return
                SystemClock.sleep(40)
            } while (SystemClock.uptimeMillis() < end)
            error("Loft $route expected $description, saw ${labels()}")
        }

        fun receipt(name: String, stored: Int) {
            val carried = 4 - stored
            val actions = buildSet {
                if (carried > 0) add("Stow 1W")
                if (stored > 0) add("Take 1W")
                if (carried > 1) add("Stow ${carried}W")
                if (stored > 1) add("Take ${stored}W")
            }
            requireScreen("$stored stored, $carried carried and $actions") { strip ->
                strip.any { "Timber loft" in it && "$stored of 6" in it &&
                    "Carrying $carried wood" in it && "Stored $stored" in it } &&
                    strip.filter { it.startsWith("Stow ") || it.startsWith("Take ") }.toSet() == actions
            }
            photo("loft-$name")
        }

        if (openFromVerifiedStall != null) openFromVerifiedStall()
        else {
            hit("Market")
            requireScreen("the active home stall with unchanged copper") { strip ->
                "Loft" in strip && strip.any { "Home stall" in it && "80C" in it }
            }
            hit("Loft")
        }
        if (route == "camp") {
            receipt("empty", 0)
            hit("Stow 1W")
            receipt("one", 1)
            hit("Stow 3W")
            receipt("full", 4)
        } else {
            // This process already cut through the stocked roof and repaired it.
            receipt("restored", 4)
            hit("Take 1W")
            receipt("three", 3)
            hit("Take 3W")
            receipt("returned", 0)
        }
    }
}
