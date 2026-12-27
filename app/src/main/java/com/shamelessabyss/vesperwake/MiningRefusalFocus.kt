package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MineResult

/** Focus-only wording for a real refusal, keyed to the input that produced it. */
internal class MiningRefusalFocus private constructor(
    val text:String,private val reason:MineResult,
    private val generation:Long,private val modeRevision:Long,private val aimX:Double,
    private val aimY:Double,private val reach:Double
) {
    private fun sameInput(generation:Long,modeRevision:Long,aimX:Double,aimY:Double,reach:Double):Boolean =
        this.generation==generation && this.modeRevision==modeRevision &&
        this.aimX==aimX && this.aimY==aimY && this.reach==reach

    fun hint(generation:Long,modeRevision:Long,aimX:Double,aimY:Double,reach:Double):String? =
        text.takeIf { sameInput(generation,modeRevision,aimX,aimY,reach) }

    companion object {
        fun update(previous:MiningRefusalFocus?,reason:MineResult,text:String?,generation:Long,
                   modeRevision:Long,aimX:Double,aimY:Double,reach:Double):MiningRefusalFocus? {
            if(text==null || (reason!=MineResult.EDIT_LIMIT && reason!=MineResult.STOCK_LIMIT &&
                    reason!=MineResult.VEIN_LIMIT)) return null
            if(previous!=null && previous.reason==reason && previous.text==text &&
                previous.sameInput(generation,modeRevision,aimX,aimY,reach)) return previous
            return MiningRefusalFocus(text,reason,generation,modeRevision,aimX,aimY,reach)
        }
    }
}
