package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Tile

/** Presentation only: exact pack requirements and gross/net output for the selected batch count. */
internal data class WorkshopBatchQuote(val spend:String,val output:String)

internal fun workshopBatchQuote(recipe:BackpackCatalog.Formula,amount:Int):WorkshopBatchQuote {
    require(amount in 1..recipe.maxBatch)
    val material=requireNotNull(recipe.outputTile)
    fun name(tile:Tile)=tile.name.lowercase().replaceFirstChar{it.uppercase()}
    val spent=recipe.ingredients.joinToString(", ") {
        if(it.tile==material && recipe.outputQuantity>=it.required) "${it.required} starting ${name(it.tile)} (reused)"
        else {
            val fromPack=if(it.tile==material) it.required+(it.required.toLong()-recipe.outputQuantity)*(amount-1L)
                else it.required.toLong()*amount
            "$fromPack ${name(it.tile)}"
        }
    }
    val gross=recipe.outputQuantity.toLong()*amount
    val reused=(recipe.ingredients.firstOrNull { it.tile==material }?.required ?: 0).toLong()*amount
    val outputName=name(material)
    val output=if(reused==0L) "Produces: $gross $outputName" else {
        val delta=gross-reused
        val sign=if(delta>0L) "+" else ""
        "Gross output: $gross $outputName · Net pack change: $sign$delta $outputName"
    }
    return WorkshopBatchQuote("Uses: $spent",output)
}
