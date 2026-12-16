package com.shamelessabyss.vesperwake.core

/** Single short-lived receipt from a completed authoritative dig; not saved or queued. */
class MiningReceipt private constructor(private val caption:String,private val tick:Long,
                                       private val generation:Long,private val modeRevision:Long) {
    fun label(at:Long,generation:Long,modeRevision:Long):String? =
        caption.takeIf { at>=tick && at-tick<72 && generation==this.generation && modeRevision==this.modeRevision }

    companion object {
        fun read(tile:Tile,result:MineResult,tick:Long,generation:Long,modeRevision:Long):MiningReceipt? {
            if(result!=MineResult.MINED || tick<0) return null
            val text=when(tile) {
                Tile.MOSS->"Mined Moss · +1"
                Tile.EARTH->"Mined Earth · +1"
                Tile.STONE->"Mined Stone · +1"
                Tile.LUMEN->"Mined Lumen · +1"
                Tile.AIR,Tile.BEDROCK->return null
            }
            return MiningReceipt(text,tick,generation,modeRevision)
        }
    }
}
