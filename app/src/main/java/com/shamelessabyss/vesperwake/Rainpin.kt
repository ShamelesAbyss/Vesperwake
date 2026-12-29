// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Only the accepted primary can light the Windlass. Never re-read
 * the aim pad or infer success from an airborne Hero. */
internal object Rainpin {
    fun side(kit:RootsPanel?,field:LeviathanScene?):Int {
        if(kit==null || field==null || kit.dead || kit.hooked || kit.riding || kit.crouched ||
            kit.guarding!=0 || kit.castWord!=0 || kit.castY!=0 || field.evading ||
            field.recovery !in 1..18 || !kit.worn.hasKit(26))return 0
        val mark=1800+field.recovery
        return when(kit.castX){mark->1; -mark-> -1; else->0}
    }
}
