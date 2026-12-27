// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A missing native forecast is unknown. Never guess the result in the UI. */
internal object NativeAffliction {
    fun resolve(seed:Long,choice:Int):Int=EidolithNativeRuntime.forgeAffliction(seed,choice)
}
