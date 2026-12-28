// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Field inscriptions advance with real excavation. Names and the line
 * count describe the work already visible. No prediction of seal depth. */
internal object Plumbline {
    private val verses=arrayOf(
        arrayOf("Strike the chalk", "Pass the spark", "Keep one flint for home"),
        arrayOf("Cup the first drop", "Bail by lantern", "Carry copper up dry"),
        arrayOf("Tap the shale", "Signal through glass", "Ring iron for the lost"))
    fun hint(family:Int,depth:Int):String {
        val line=verses[family-1][if(depth>=9)2 else if(depth>=4)1 else 0]
        return "$depth down   /   $line"
    }
}
