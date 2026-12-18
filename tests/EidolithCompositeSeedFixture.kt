// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith
fun main() {
    val p = EidolithSeededCameraRoute.Point(-36, -8)
    val route = EidolithSeededCameraRoute.prepare(0xE1D0117L, p, 48, 32, listOf(p))
    val wire = route.newRustInput()
    val data = ByteArray(wire.remaining())
    wire.get(data)
    println(data.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') })
}
