package com.shamelessabyss.vesperwake.core

/** One immutable visual receipt for a completed world-lane mining action. It cannot mine or award stock. */
class MiningChipBurst private constructor(
    val x:Int,val y:Int,val material:Tile,val tick:Long,val controlsGeneration:Long,val modeRevision:Long,
) {
    fun ageAt(tick:Long,controlsGeneration:Long,modeRevision:Long):Int? {
        if(tick<this.tick || controlsGeneration<0 || modeRevision<0 ||
            controlsGeneration!=this.controlsGeneration || modeRevision!=this.modeRevision) return null
        val age=tick-this.tick
        return if(age<DURATION_TICKS) age.toInt() else null
    }

    companion object {
        const val DURATION_TICKS=16
        fun read(x:Int,y:Int,material:Tile,result:MineResult,tick:Long,
                 controlsGeneration:Long,modeRevision:Long):MiningChipBurst? {
            // Saturated save clocks cannot advance beyond the declared visual lifetime.
            if(result!=MineResult.MINED || tick<0 || tick>Long.MAX_VALUE-DURATION_TICKS ||
                controlsGeneration<0 || modeRevision<0 ||
                x !in -999_999..999_999 || y !in -96..127) return null
            if(material!=Tile.EARTH && material!=Tile.MOSS && material!=Tile.STONE && material!=Tile.LUMEN) return null
            return MiningChipBurst(x,y,material,tick,controlsGeneration,modeRevision)
        }
    }
}
