package com.shamelessabyss.vesperwake.core

/** Seed suggestions, never a save, teleport, reward, or alternate generation path. */
enum class FieldRoutePreset(val seed:Long,val title:String,val hint:String) {
    FIRST_LIGHT(FirstLightRoute.SEED,"First Light Below",
        "Mine, craft a pick, and find a light worth carrying home."),
    VITRIAL_ROAD(-8L,"Vitrial Road",
        "Travel east from Lanternfen. In a clear night across the Steppe boundary, listen for the glass-toned score.");

    companion object {
        fun fromSeedField(value:String):FieldRoutePreset? {
            val seed=WorldSlots.parseSeed(value) ?:return null
            return entries.firstOrNull { it.seed==seed }
        }
    }
}
