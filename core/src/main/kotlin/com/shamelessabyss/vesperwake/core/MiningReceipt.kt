package com.shamelessabyss.vesperwake.core

/** Single short-lived receipt from a completed authoritative dig; not saved or queued. */
class MiningReceipt private constructor(private val caption:String,private val tick:Long,
                                       private val generation:Long,private val modeRevision:Long) {
    fun label(at:Long,generation:Long,modeRevision:Long):String? =
        caption.takeIf { at>=tick && at-tick<72 && generation==this.generation && modeRevision==this.modeRevision }

    companion object {
        // A vertical cut can take multiple cells. Name only the stock
        // that actually arrived, never infer a gift or a harvest from art.
        fun cut(mossGained:Int):String? =
            if(mossGained>0)"Mined Moss · +$mossGained" else null

        fun read(tile:Tile,result:MineResult,tick:Long,generation:Long,modeRevision:Long,
                 mossGained:Int=if(tile==Tile.MOSS)1 else 0):MiningReceipt? {
            if(result!=MineResult.MINED || tick<0) return null
            val text=when(tile) {
                Tile.MOSS->cut(mossGained) ?: return null
                Tile.EARTH->"Mined Earth · +1"
                Tile.STONE->"Mined Stone · +1"
                Tile.LUMEN->"Mined Lumen · +1"
                Tile.AIR,Tile.BEDROCK->return null
            }
            val caption=if(tile!=Tile.MOSS && mossGained>0)"$text · Moss +$mossGained" else text
            return MiningReceipt(caption,tick,generation,modeRevision)
        }
    }
}
