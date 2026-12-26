package com.shamelessabyss.vesperwake.core

enum class CosmeticTier(val rain:Int,val redrawDelayMs:Long) {
    FULL(48,0), REDUCED(20,22), CRITICAL(4,33);
    fun rainStreaks(reduceWeatherMotion:Boolean):Int=if(reduceWeatherMotion) 0 else rain
    fun wetLampAccent(reduceWeatherMotion:Boolean,tilePixels:Float):Boolean=
        !reduceWeatherMotion && this==FULL && tilePixels>=28f
}
enum class ThermalReport { PLATFORM_STATUS, UNAVAILABLE, STALE_SAMPLE }
data class ThermalVisuals(val tier:CosmeticTier,val report:ThermalReport,val rawStatus:Int?) {
    /** Spare RRT1 work after publishing the requested view. All simulation,
     * edits, collision and visible samples bypass this decision. */
    fun spareTerrain(tick:Long,elapsedNs:Long,displayHz:Int):Boolean {
        if(tier==CosmeticTier.CRITICAL || rawStatus==3 || elapsedNs<0L)return false
        val budget=minOf(5_000_000L, 400_000_000L/displayHz.coerceIn(60,240))
        if(tier==CosmeticTier.REDUCED)return tick%4L==0L && elapsedNs<=budget/2L
        return elapsedNs<=budget
    }
}

/** Android OS reports a severity code, never a temperature. This governor only limits drawings. */
class VisualThermals {
    companion object {
        const val CRITICAL_RECOVERY_MS=10_000L
        const val REDUCED_RECOVERY_MS=15_000L
        const val MAX_SAMPLE_GAP_MS=3_000L
    }
    private var tier=CosmeticTier.FULL
    private var last=-1L
    private var coolSince=-1L
    fun interruptSampling() { coolSince=-1L }
    fun update(now:Long,raw:Int?):ThermalVisuals {
        if(now<0 || now<last) { coolSince=-1L; return ThermalVisuals(tier,ThermalReport.STALE_SAMPLE,null) }
        if(last<0 || now-last>MAX_SAMPLE_GAP_MS) coolSince=-1L
        last=now
        val desired=when(raw) {
            0,1 -> CosmeticTier.FULL
            2,3 -> CosmeticTier.REDUCED
            4,5,6 -> CosmeticTier.CRITICAL
            else -> { coolSince=-1L; return ThermalVisuals(tier,ThermalReport.UNAVAILABLE,null) }
        }
        when {
            desired.ordinal>tier.ordinal -> { tier=desired; coolSince=-1L }
            desired==tier -> coolSince=-1L
            else -> {
                if(coolSince<0) coolSince=now
                val delay=if(tier==CosmeticTier.CRITICAL) CRITICAL_RECOVERY_MS else REDUCED_RECOVERY_MS
                if(now-coolSince>=delay) { tier=CosmeticTier.entries[tier.ordinal-1]; coolSince=-1L }
            }
        }
        return ThermalVisuals(tier,ThermalReport.PLATFORM_STATUS,raw)
    }
}
