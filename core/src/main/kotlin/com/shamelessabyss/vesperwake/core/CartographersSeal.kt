package com.shamelessabyss.vesperwake.core

import java.util.zip.CRC32

/** Canonical local Living World preview recipe. CRC detects typos; it does not authenticate. */
object CartographersSeal {
    const val MAX_LENGTH=96
    private const val PREFIX="vw1"

    fun encode(plan:LivingWorldPlan):String {
        val d=plan.descriptor
        val payload=listOf(PREFIX,d.size.key,d.seed.toString(),d.version.toString(),
            d.blueprintVersion.toString(),plan.galleryVersion?.toString() ?: "none",
            plan.anomalyMode.storageKey,plan.anomalyVersion.toString(),plan.version.toString()).joinToString("|")
        return "$payload|${checksum(payload)}"
    }

    /** Parses a bounded description only. Does not create/open a Sandbox, run a simulation or access files. */
    fun decode(code:String):LivingWorldPlan? {
        if(code.length !in 1..MAX_LENGTH || code.any { it !in '!'..'~' }) return null
        val fields=code.split('|',limit=11)
        if(fields.size!=10 || fields[0]!=PREFIX ||
            fields[3]!=LivingWorldDescriptor.VERSION.toString() ||
            fields[4]!=RegionBlueprint.VERSION.toString() ||
            fields[7]!=RegionAnomalies.VERSION.toString() ||
            fields[8]!=LivingWorldPlan.VERSION.toString()) return null
        val size=LivingWorldDescriptor.Size.entries.firstOrNull { it.key==fields[1] } ?:return null
        val seed=fields[2].toLongOrNull() ?:return null
        if(seed.toString()!=fields[2]) return null
        val gallery=when(fields[5]) {
            "none" -> null
            RegionCaves.VERSION.toString() -> RegionCaves.VERSION
            else -> return null
        }
        val mode=RegionAnomalies.Mode.entries.firstOrNull { it.storageKey==fields[6] } ?:return null
        val payload=code.substring(0,code.lastIndexOf('|'))
        if(fields[9]!=checksum(payload)) return null
        return LivingWorldPlan(LivingWorldDescriptor(size,seed),gallery,mode)
    }

    private fun checksum(asciiPayload:String):String =
        CRC32().apply { update(asciiPayload.toByteArray(Charsets.US_ASCII)) }.value.toString(16).padStart(8,'0')
}
